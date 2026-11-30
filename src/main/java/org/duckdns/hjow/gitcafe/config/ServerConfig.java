package org.duckdns.hjow.gitcafe.config;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * 서버 기동 설정(포트, 바인딩 주소)을 ~/.gitcafe/gitcafe.properties 파일에서 읽고 쓰는 클래스.
 *
 * <p>이 값들은 서버를 띄우기 전에 필요하므로 DB 가 아닌 파일에 둔다.
 * 값을 바꾸고 {@link #save()} 로 저장할 수 있지만, 바뀐 값은 GitCafe 를 재시작해야 적용된다.</p>
 *
 * <p>사용법: {@link #load(GitCafeHome)} 로 읽는다. 파일이 없으면 기본값으로 새로 만든다.</p>
 */
public final class ServerConfig {

    /** 포트 기본값. */
    public static final int DEFAULT_PORT = 8080;

    /** 바인딩 주소 기본값. (모든 네트워크 인터페이스) */
    public static final String DEFAULT_BIND_ADDRESS = "0.0.0.0";

    /** 설정 파일에서 포트를 나타내는 키. */
    public static final String KEY_PORT = "server.port";

    /** 설정 파일에서 바인딩 주소를 나타내는 키. */
    public static final String KEY_BIND_ADDRESS = "server.bind";

    /** 이 클래스의 로거. */
    private static final Logger LOG = Logger.getLogger(ServerConfig.class.getName());

    /** 설정 파일. */
    private final File file;

    /** 서버가 사용할 포트. */
    private int port = DEFAULT_PORT;

    /** 서버가 바인딩할 주소. */
    private String bindAddress = DEFAULT_BIND_ADDRESS;

    /**
     * 지정한 파일을 설정 파일로 사용하는 객체를 기본값으로 만든다.
     *
     * @param file 설정 파일
     */
    private ServerConfig(File file) {
        this.file = file;
    }

    /**
     * 설정 파일을 읽어 객체를 만든다. 파일이 없으면 기본값으로 파일을 새로 만든다.
     * 값이 없거나 잘못된 항목은 기본값으로 대신하고 경고 로그를 남긴다.
     *
     * @param home GitCafe 데이터 디렉토리
     * @return 읽어 들인 서버 기동 설정
     * @throws IOException 파일을 읽거나 만들 수 없는 경우
     */
    public static ServerConfig load(GitCafeHome home) throws IOException {
        ServerConfig config = new ServerConfig(home.getPropertiesFile());
        if (!config.file.isFile()) {
            config.save();
            return config;
        }
        Properties props = new Properties();
        try (Reader reader = new InputStreamReader(new FileInputStream(config.file), StandardCharsets.UTF_8)) {
            props.load(reader);
        }
        String portText = props.getProperty(KEY_PORT);
        if (portText != null) {
            try {
                config.setPort(Integer.parseInt(portText.trim()));
            } catch (IllegalArgumentException e) {
                LOG.warning("설정 파일의 " + KEY_PORT + " 값이 올바르지 않아 기본값 " + DEFAULT_PORT + " 을 사용합니다: " + portText);
            }
        }
        String bindText = props.getProperty(KEY_BIND_ADDRESS);
        if (bindText != null) {
            try {
                config.setBindAddress(bindText);
            } catch (IllegalArgumentException e) {
                LOG.warning("설정 파일의 " + KEY_BIND_ADDRESS + " 값이 올바르지 않아 기본값 " + DEFAULT_BIND_ADDRESS + " 을 사용합니다.");
            }
        }
        return config;
    }

    /**
     * 현재 값을 설정 파일에 저장한다. 임시 파일에 먼저 쓴 뒤 바꿔치기하므로, 저장 도중 문제가 생겨도 기존 파일은 깨지지 않는다.
     *
     * @throws IOException 파일을 쓸 수 없는 경우
     */
    public synchronized void save() throws IOException {
        Properties props = new Properties();
        props.setProperty(KEY_PORT, String.valueOf(port));
        props.setProperty(KEY_BIND_ADDRESS, bindAddress);
        File parent = file.getParentFile();
        Files.createDirectories(parent.toPath());
        File temp = new File(parent, file.getName() + ".tmp");
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(temp), StandardCharsets.UTF_8)) {
            props.store(writer, "GitCafe server settings (restart required after change)");
        }
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * 서버가 사용할 포트를 반환한다.
     *
     * @return 포트 (1 ~ 65535)
     */
    public synchronized int getPort() {
        return port;
    }

    /**
     * 서버가 사용할 포트를 바꾼다. {@link #save()} 를 호출해야 파일에 반영되고, 재시작해야 적용된다.
     *
     * @param port 포트 (1 ~ 65535)
     * @throws IllegalArgumentException 범위를 벗어난 값인 경우
     */
    public synchronized void setPort(int port) {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("포트는 1 이상 65535 이하여야 합니다: " + port);
        }
        this.port = port;
    }

    /**
     * 서버가 바인딩할 주소를 반환한다.
     *
     * @return 바인딩 주소 (예: 0.0.0.0, 127.0.0.1)
     */
    public synchronized String getBindAddress() {
        return bindAddress;
    }

    /**
     * 서버가 바인딩할 주소를 바꾼다. {@link #save()} 를 호출해야 파일에 반영되고, 재시작해야 적용된다.
     *
     * @param bindAddress 바인딩 주소. 영문, 숫자, 점, 콜론, 하이픈만 쓸 수 있다.
     * @throws IllegalArgumentException 비어 있거나 허용되지 않는 문자가 있는 경우
     */
    public synchronized void setBindAddress(String bindAddress) {
        String value = bindAddress == null ? "" : bindAddress.trim();
        if (value.isEmpty() || value.length() > 255 || !value.matches("[A-Za-z0-9.:\\-]+")) {
            throw new IllegalArgumentException("바인딩 주소가 올바르지 않습니다.");
        }
        this.bindAddress = value;
    }

    /**
     * 설정 파일의 위치를 반환한다.
     *
     * @return 설정 파일
     */
    public File getFile() {
        return file;
    }
}
