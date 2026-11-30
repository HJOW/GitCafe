package org.duckdns.hjow.gitcafe.http;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

/**
 * java.net.ServerSocket 위에 직접 구현한 HTTP/1.1 서버.
 *
 * <p>연결을 받는 스레드 하나와, 연결마다 요청을 처리하는 스레드 풀로 이루어진다.
 * 지원 범위: keep-alive, Content-Length 와 chunked 본문(요청/응답), gzip 요청 본문, Expect: 100-continue.
 * TLS 실행 환경을 제공하면 같은 요청 처리기로 HTTPS 를 제공한다.</p>
 *
 * <p>사용법</p>
 * <pre>
 * HttpServer server = new HttpServer("0.0.0.0", 8080, handler);
 * server.start();   // 포트를 열고 요청을 받기 시작한다.
 * ...
 * server.stop();    // 포트를 닫고 진행 중인 연결을 정리한다.
 * </pre>
 */
public final class HttpServer {

    /**
     * 포트를 연 뒤, 첫 연결을 처리하기 전에 끝내야 하는 기동 작업.
     */
    @FunctionalInterface
    public interface BeforeAccept {

        /**
         * 기동 작업을 실행한다. 실패하면 서버 소켓을 닫고 기동을 중단한다.
         *
         * @throws IOException 기동 작업에 실패한 경우
         */
        void run() throws IOException;
    }

    /** 새 연결에서 첫 요청의 헤더를 기다리는 최대 시간. (밀리초) */
    public static final int REQUEST_TIMEOUT_MS = 30_000;

    /** 연결 유지 상태에서 다음 요청을 기다리는 최대 시간. (밀리초) */
    public static final int KEEP_ALIVE_TIMEOUT_MS = 15_000;

    /** 요청 본문을 읽는 동안 다음 데이터를 기다리는 최대 시간. (밀리초) 데이터가 계속 들어오는 한 초과되지 않는다. */
    public static final int BODY_TIMEOUT_MS = 60_000;

    /** 동시에 처리할 수 있는 최대 연결 수. 넘는 연결은 바로 닫는다. */
    public static final int MAX_CONNECTIONS = 200;

    /** 요청이 없어도 유지하는 작업 스레드 수. */
    private static final int CORE_THREADS = 8;

    /** 운영체제가 대기시켜 주는 연결 요청의 수. */
    private static final int BACKLOG = 100;

    /** 종료할 때 진행 중인 요청이 끝나기를 기다리는 최대 시간. (초) */
    private static final int STOP_WAIT_SECONDS = 5;

    /** 이 클래스의 로거. */
    private static final Logger LOG = Logger.getLogger(HttpServer.class.getName());

    /** 바인딩할 주소. */
    private final String bindAddress;

    /** 열 포트. 0 이면 빈 포트를 자동으로 고른다. */
    private final int port;

    /** 모든 요청을 넘겨받는 최상위 핸들러. */
    private final HttpHandler handler;

    /** HTTPS 서버 소켓을 만들 실행 환경. HTTP 이면 null. */
    private final SSLContext tls;

    /** 현재 열려 있는 클라이언트 소켓들. 종료할 때 한꺼번에 닫기 위해 보관한다. */
    private final Set<Socket> connections = ConcurrentHashMap.newKeySet();

    /** 작업 스레드 이름에 붙이는 순번. */
    private final AtomicInteger threadNumber = new AtomicInteger(1);

    /** 연결을 받는 서버 소켓. 시작 전에는 null. */
    private ServerSocket serverSocket;

    /** 연결을 처리하는 스레드 풀. 시작 전에는 null. */
    private ThreadPoolExecutor executor;

    /** 종료 절차가 시작되었으면 true. */
    private volatile boolean stopping;

    /**
     * 서버 객체를 만든다. 이 시점에는 포트를 열지 않는다.
     *
     * @param bindAddress 바인딩할 주소 (예: 0.0.0.0, 127.0.0.1)
     * @param port        열 포트. 0 이면 빈 포트를 자동으로 고른다.
     * @param handler     모든 요청을 넘겨받는 최상위 핸들러
     */
    public HttpServer(String bindAddress, int port, HttpHandler handler) {
        this(bindAddress, port, handler, null);
    }

    /**
     * HTTP 또는 HTTPS 서버 객체를 만든다. 이 시점에는 포트를 열지 않는다.
     *
     * @param bindAddress 바인딩할 주소
     * @param port 열 포트. 0 이면 빈 포트를 자동으로 고른다.
     * @param handler 모든 요청을 넘겨받는 최상위 핸들러
     * @param tls TLS 실행 환경. null 이면 HTTP 서버.
     */
    public HttpServer(String bindAddress, int port, HttpHandler handler, SSLContext tls) {
        if (handler == null) {
            throw new IllegalArgumentException("handler 는 null 일 수 없습니다.");
        }
        this.bindAddress = bindAddress;
        this.port = port;
        this.handler = handler;
        this.tls = tls;
    }

    /**
     * 포트를 열고 요청을 받기 시작한다. 연결을 받는 스레드는 데몬이 아니므로, {@link #stop()} 을 호출할 때까지 프로그램이 종료되지 않는다.
     *
     * @throws IOException           포트를 열 수 없는 경우 (이미 사용 중인 경우 포함)
     * @throws IllegalStateException 이미 시작했거나 종료한 경우
     */
    public synchronized void start() throws IOException {
        start(null);
    }

    /**
     * 포트를 열고 지정된 기동 작업을 끝낸 뒤 요청을 받기 시작한다.
     *
     * @param beforeAccept 리스너를 열고 요청을 받기 전에 끝낼 작업. 없으면 null.
     * @throws IOException 포트를 열거나 기동 작업을 끝낼 수 없는 경우
     * @throws IllegalStateException 이미 시작했거나 종료한 경우
     */
    public synchronized void start(BeforeAccept beforeAccept) throws IOException {
        if (serverSocket != null || stopping) {
            throw new IllegalStateException("서버를 다시 시작할 수 없습니다.");
        }
        ServerSocket created = tls == null ? new ServerSocket() : tls.getServerSocketFactory().createServerSocket();
        try {
            if (created instanceof SSLServerSocket) {
                configureTls((SSLServerSocket) created);
            }
            created.bind(new InetSocketAddress(InetAddress.getByName(bindAddress), port), BACKLOG);
            if (beforeAccept != null) {
                beforeAccept.run();
            }
        } catch (IOException | RuntimeException e) {
            try {
                created.close();
            } catch (IOException closeError) {
                e.addSuppressed(closeError);
            }
            throw e;
        }
        serverSocket = created;
        ThreadFactory threadFactory = r -> {
            Thread thread = new Thread(r, "gitcafe-http-" + threadNumber.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
        executor = new ThreadPoolExecutor(CORE_THREADS, MAX_CONNECTIONS, 60L, TimeUnit.SECONDS,
                new SynchronousQueue<Runnable>(), threadFactory);
        Thread acceptThread = new Thread(this::acceptLoop, "gitcafe-http-accept");
        acceptThread.setDaemon(false);
        acceptThread.start();
    }

    /**
     * 런타임에서 기본으로 활성화된 프로토콜 중 TLS 1.2 이상만 허용한다.
     *
     * @param socket TLS 서버 소켓
     * @throws IOException 지원되는 프로토콜이 없는 경우
     */
    private static void configureTls(SSLServerSocket socket) throws IOException {
        List<String> allowed = new ArrayList<String>();
        for (String protocol : socket.getEnabledProtocols()) {
            if (protocol.matches("TLSv1\\.(?:[2-9]|[1-9][0-9]+)")) {
                allowed.add(protocol);
            }
        }
        if (allowed.isEmpty()) {
            throw new IOException("HTTPS 를 쓰려면 TLS 1.2 이상이 필요합니다.");
        }
        socket.setEnabledProtocols(allowed.toArray(new String[0]));
    }

    /**
     * 새 연결을 받아 스레드 풀에 넘기는 반복문. 서버가 종료될 때까지 돈다.
     */
    private void acceptLoop() {
        while (!stopping) {
            Socket socket;
            try {
                socket = serverSocket.accept();
            } catch (IOException e) {
                if (stopping) {
                    break;
                }
                LOG.log(Level.WARNING, "연결을 받는 중 오류가 발생했습니다.", e);
                try {
                    Thread.sleep(100);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
                continue;
            }
            connections.add(socket);
            try {
                executor.execute(new HttpConnection(this, socket, handler));
            } catch (RejectedExecutionException e) {
                connections.remove(socket);
                closeQuietly(socket);
                if (!stopping) {
                    LOG.warning("동시 연결 수(" + MAX_CONNECTIONS + ")를 넘어 새 연결을 거부했습니다.");
                }
            }
        }
    }

    /**
     * 포트를 닫고 진행 중인 연결을 정리한다. 여러 번 호출해도 된다.
     */
    public synchronized void stop() {
        if (stopping) {
            return;
        }
        stopping = true;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException e) {
                LOG.log(Level.FINE, "서버 소켓을 닫지 못했습니다.", e);
            }
        }
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(STOP_WAIT_SECONDS, TimeUnit.SECONDS)) {
                    for (Socket socket : connections) {
                        closeQuietly(socket);
                    }
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                executor.shutdownNow();
            }
        }
        for (Socket socket : connections) {
            closeQuietly(socket);
        }
        connections.clear();
    }

    /**
     * 종료 절차가 시작되었는지 확인한다. 연결 처리기가 다음 요청을 받을지 결정할 때 쓴다.
     *
     * @return 종료 중이면 true
     */
    boolean isStopping() {
        return stopping;
    }

    /**
     * 연결 처리기가 소켓을 닫았음을 알린다.
     *
     * @param socket 닫힌 소켓
     */
    void connectionClosed(Socket socket) {
        connections.remove(socket);
    }

    /**
     * 실제로 열린 포트를 반환한다. 포트를 0 으로 지정했을 때 자동으로 골라진 포트를 알 수 있다.
     *
     * @return 열린 포트. 아직 시작하지 않았으면 생성자에 지정한 포트.
     */
    public synchronized int getPort() {
        return serverSocket == null ? port : serverSocket.getLocalPort();
    }

    /**
     * 바인딩 주소를 반환한다.
     *
     * @return 바인딩 주소
     */
    public String getBindAddress() {
        return bindAddress;
    }

    /**
     * 소켓을 닫고, 실패해도 무시한다.
     *
     * @param socket 닫을 소켓
     */
    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException e) {
            LOG.log(Level.FINEST, "소켓을 닫지 못했습니다.", e);
        }
    }
}
