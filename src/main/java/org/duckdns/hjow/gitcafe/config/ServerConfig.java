package org.duckdns.hjow.gitcafe.config;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * 서버 기동 설정을 ~/.gitcafe/gitcafe.properties 파일에서 읽고 쓰는 클래스.
 *
 * <p>이 값들은 서버를 띄우기 전에 필요하므로 DB 가 아닌 파일에 둔다.
 * 값을 바꾸고 {@link #save()} 로 저장할 수 있지만, 바뀐 값은 GitCafe 를 재시작해야 적용된다.</p>
 *
 * <p>사용법: {@link #load(GitCafeHome)} 로 읽는다. 파일이 없으면 기본값으로 새로 만든다.</p>
 */
public final class ServerConfig {

    /** 포트 기본값. 기동 매개변수(-p)도 설정 파일의 포트도 없을 때 쓴다. */
    public static final int DEFAULT_PORT = 9905;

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

    /** 시작할 때 읽어 둔 설정 항목. */
    private final Properties properties = new Properties();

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
        try (StringReader reader = new StringReader(read(config.file.toPath()))) {
            config.properties.load(reader);
        }
        String portText = config.properties.getProperty(KEY_PORT);
        if (portText != null) {
            try {
                config.setPort(Integer.parseInt(portText.trim()));
            } catch (IllegalArgumentException e) {
                LOG.warning("설정 파일의 " + KEY_PORT + " 값이 올바르지 않아 기본값 " + DEFAULT_PORT + " 을 사용합니다: " + portText);
            }
        }
        String bindText = config.properties.getProperty(KEY_BIND_ADDRESS);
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
        save(true);
    }

    /**
     * 초기설정 전 지정한 포트만 저장한다.
     *
     * @throws IOException 파일을 쓸 수 없는 경우
     */
    public synchronized void savePort() throws IOException {
        save(false);
    }

    /**
     * 설정 파일에서 포트와 선택적으로 바인딩 주소를 바꾼다. 나머지 키, 주석, 줄바꿈을 그대로 둔다.
     *
     * @param saveBind 바인딩 주소도 저장할지 여부
     * @throws IOException 파일을 읽거나 쓸 수 없는 경우
     */
    private void save(boolean saveBind) throws IOException {
        Path path = file.toPath();
        Path parent = path.getParent();
        Files.createDirectories(parent);
        String source = Files.exists(path) ? read(path) : "# GitCafe server settings (restart required after change)\n";
        String updated = replaceProperty(source, KEY_PORT, Integer.toString(port));
        if (saveBind) {
            updated = replaceProperty(updated, KEY_BIND_ADDRESS, bindAddress);
        }
        Path temp = Files.createTempFile(parent, file.getName() + ".", ".tmp");
        try {
            Files.write(temp, updated.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /**
     * UTF-8 설정 파일을 줄바꿈을 포함해 그대로 읽는다.
     *
     * @param path 설정 파일 경로
     * @return 파일 내용
     * @throws IOException 파일을 읽을 수 없는 경우
     */
    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    /**
     * 여러 물리 줄에 걸칠 수 있는 properties 항목을 찾아 바꾼다.
     *
     * @param source 기존 파일 내용
     * @param key 바꿀 키
     * @param value 줄바꿈과 역슬래시가 없는 검증된 값
     * @return 새 파일 내용
     * @throws IOException 항목을 해석할 수 없는 경우
     */
    private static String replaceProperty(String source, String key, String value) throws IOException {
        String[] lines = source.split("(?<=\\n)|(?<=\\r)(?!\\n)");
        String defaultEnding = lines.length == 0 ? "" : lineEnding(lines[0]);
        if (defaultEnding.isEmpty()) {
            defaultEnding = System.lineSeparator();
        }
        String replacement = key + "=" + value;
        StringBuilder result = new StringBuilder(source.length() + replacement.length() + 2);
        boolean found = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String leading = line.trim();
            if (leading.isEmpty() || leading.startsWith("#") || leading.startsWith("!")) {
                result.append(line);
                continue;
            }
            StringBuilder entry = new StringBuilder(line);
            while (i + 1 < lines.length && continues(line)) {
                line = lines[++i];
                entry.append(line);
            }
            Properties property = new Properties();
            property.load(new StringReader(entry.toString()));
            if (property.containsKey(key)) {
                result.append(replacement).append(lineEnding(line));
                found = true;
            } else {
                result.append(entry);
            }
        }
        if (!found) {
            if (result.length() > 0 && lineEnding(source).isEmpty()) {
                // 줄 끝의 홀수 역슬래시가 다음 항목을 이어 읽게 하지 않는다.
                result.append(defaultEnding);
                if (continues(lines[lines.length - 1])) {
                    result.append(defaultEnding);
                }
            } else if (lines.length > 0 && continues(lines[lines.length - 1])) {
                result.append(defaultEnding);
            }
            result.append(replacement).append(defaultEnding);
        }
        return result.toString();
    }

    /**
     * 물리 줄 끝에 있는 줄바꿈을 반환한다.
     *
     * @param line 물리 줄
     * @return CRLF, LF, CR 또는 빈 문자열
     */
    private static String lineEnding(String line) {
        if (line.endsWith("\r\n")) {
            return "\r\n";
        }
        if (line.endsWith("\n") || line.endsWith("\r")) {
            return line.substring(line.length() - 1);
        }
        return "";
    }

    /**
     * 줄 끝의 이스케이프가 다음 줄을 이어 읽게 하는지 확인한다.
     *
     * @param line 항목에 속한 물리 줄
     * @return 줄 끝의 역슬래시 개수가 홀수이면 true
     */
    private static boolean continues(String line) {
        int end = line.length() - lineEnding(line).length();
        int start = end;
        while (start > 0 && line.charAt(start - 1) == '\\') {
            start--;
        }
        return (end - start) % 2 != 0;
    }

    /**
     * 시작할 때 읽은 부가 설정 값을 반환한다.
     *
     * @param key 설정 키
     * @return 파일의 값. 없으면 null.
     */
    String getProperty(String key) {
        return properties.getProperty(key);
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
        requirePort(port);
        this.port = port;
    }

    /**
     * 저장 또는 실행에 쓸 포트의 범위를 검사한다.
     *
     * @param port 검사할 포트
     * @throws IllegalArgumentException 포트가 1~65535 범위 밖인 경우
     */
    static void requirePort(int port) {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("포트는 1 이상 65535 이하여야 합니다: " + port);
        }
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
