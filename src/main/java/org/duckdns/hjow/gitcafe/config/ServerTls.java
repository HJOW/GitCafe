package org.duckdns.hjow.gitcafe.config;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * 기동 설정에서 TLS 서버의 개인키와 인증서 체인을 검증하고 JSSE 실행 환경을 만든다.
 */
public final class ServerTls {

    /** 키 저장소 경로 설정. */
    private static final String STORE = "server.ssl.keystore";
    /** 키 저장소 비밀번호 설정. */
    private static final String STORE_PASSWORD = "server.ssl.keystore.password";
    /** 키 저장소 형식 설정. */
    private static final String STORE_TYPE = "server.ssl.keystore.type";
    /** 키 저장소의 개인키 별칭 설정. */
    private static final String KEY_ALIAS = "server.ssl.key.alias";
    /** 개인키 비밀번호 설정. */
    private static final String KEY_PASSWORD = "server.ssl.key.password";
    /** PEM 서버 인증서 경로 설정. */
    private static final String CERT = "server.ssl.certificate";
    /** PEM 개인키 경로 설정. */
    private static final String KEY = "server.ssl.certificate.key";
    /** PEM 중간 인증서 체인 경로 설정. */
    private static final String CHAIN = "server.ssl.certificate.chain";
    /** Base64 로 인코딩한 PEM 인증서 블록. */
    private static final Pattern CERT_BLOCK = Pattern.compile(
            "-----BEGIN CERTIFICATE-----\\s+([A-Za-z0-9+/=\\s]+)-----END CERTIFICATE-----");
    /** 인증서 만료와 유효 기간 경고를 남기는 로거. */
    private static final Logger LOG = Logger.getLogger(ServerTls.class.getName());

    /** 인증서와 개인키를 사용해 서버 소켓을 여는 JSSE 실행 환경. */
    private final SSLContext context;
    /** 서버가 클라이언트에게 제시하는 첫 인증서. */
    private final X509Certificate certificate;

    /**
     * 기동 시 사용한 TLS 실행 환경과 인증서를 보관한다.
     *
     * @param context 서버 소켓용 실행 환경
     * @param certificate 서버 인증서
     */
    private ServerTls(SSLContext context, X509Certificate certificate) {
        this.context = context;
        this.certificate = certificate;
    }

    /**
     * 설정한 방식으로 TLS 를 준비한다. 항목이 하나라도 설정되었으면 설정 오류를 그대로 보고한다.
     *
     * @param config 서버 기동 설정
     * @return TLS 실행 환경. SSL 항목을 설정하지 않았으면 null.
     * @throws IOException 인증서나 설정을 사용할 수 없는 경우
     */
    public static ServerTls load(ServerConfig config) throws IOException {
        boolean useStore = hasAny(config, STORE, STORE_PASSWORD, STORE_TYPE, KEY_ALIAS, KEY_PASSWORD);
        boolean usePem = hasAny(config, CERT, KEY, CHAIN);
        if (!useStore && !usePem) {
            return null;
        }
        if (useStore && usePem) {
            throw failure(STORE + ", " + CERT, config.getFile().toPath(), "키 저장소와 PEM 설정 중 하나만 사용해 주세요.");
        }
        String setting = useStore ? STORE : CERT;
        Path path = resolve(config, setting);
        KeyStore.PrivateKeyEntry entry = useStore ? fromStore(config, path) : fromPem(config, path);
        X509Certificate certificate = (X509Certificate) entry.getCertificate();
        char[] password = new char[0];
        try {
            // 선택한 개인키만 따로 넣어 다른 별칭의 키가 사용되지 않게 한다.
            KeyStore identity = KeyStore.getInstance("JKS");
            identity.load(null, null);
            identity.setKeyEntry("gitcafe", entry.getPrivateKey(), password, entry.getCertificateChain());
            KeyManagerFactory manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            manager.init(identity, password);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(manager.getKeyManagers(), null, null);
            return new ServerTls(context, certificate);
        } catch (GeneralSecurityException | IOException e) {
            throw failure(setting, path, "TLS 서버의 인증서와 개인키를 준비할 수 없습니다.");
        }
    }

    /**
     * 설정 파일에 주어진 키가 하나라도 적혀 있는지 확인한다.
     *
     * @param config 서버 기동 설정
     * @param settings 검사할 설정 키
     * @return 하나라도 있으면 true
     */
    private static boolean hasAny(ServerConfig config, String... settings) {
        for (String setting : settings) {
            if (config.getProperty(setting) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * 설정에 적힌 파일 경로를 절대 경로로 해석한다.
     *
     * @param config 서버 기동 설정
     * @param setting 경로를 담은 설정 키
     * @return 읽을 수 있는 일반 파일의 경로
     * @throws IOException 값이 없거나 파일 경로가 올바르지 않은 경우
     */
    private static Path resolve(ServerConfig config, String setting) throws IOException {
        String value = config.getProperty(setting);
        Path configFile = config.getFile().toPath();
        if (value == null || value.trim().isEmpty()) {
            throw failure(setting, configFile, "파일 경로를 지정해 주세요.");
        }
        if (value.codePoints().anyMatch(Character::isISOControl)) {
            throw failure(setting, configFile, "파일 경로에 제어 문자를 사용할 수 없습니다.");
        }
        try {
            Path path = configuredPath(config, value);
            if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
                throw failure(setting, path, "파일이 없거나 읽을 수 없습니다.");
            }
            return path;
        } catch (InvalidPathException e) {
            throw failure(setting, configFile, "파일 경로가 올바르지 않습니다.");
        }
    }

    /**
     * 설정 파일의 위치를 기준으로 인증서 경로를 해석한다.
     *
     * @param config 서버 기동 설정
     * @param value 설정에 적힌 절대 또는 상대 경로
     * @return 정규화한 절대 경로
     */
    private static Path configuredPath(ServerConfig config, String value) {
        return config.getFile().toPath().getParent().resolve(Paths.get(value.trim())).toAbsolutePath().normalize();
    }

    /**
     * 백업에서 제외할 인증서 및 키 파일의 실제 경로를 반환한다. 저장소 아래에 놓인 경우에도 제외한다.
     *
     * @param home GitCafe 데이터 디렉토리
     * @return 키 저장소, 인증서, 키, 체인 중 현재 존재하는 파일의 경로
     * @throws IOException 설정 파일 또는 존재하는 파일의 경로를 확인할 수 없는 경우
     */
    public static Set<Path> backupExclusions(GitCafeHome home) throws IOException {
        if (!home.getPropertiesFile().isFile()) {
            return Collections.emptySet();
        }
        ServerConfig config = ServerConfig.load(home);
        Set<Path> excluded = new HashSet<Path>();
        for (String setting : new String[] {STORE, CERT, KEY, CHAIN}) {
            String value = config.getProperty(setting);
            if (value == null || value.trim().isEmpty()) {
                continue;
            }
            try {
                excluded.add(configuredPath(config, value).toRealPath());
            } catch (NoSuchFileException | InvalidPathException e) {
                // 존재하지 않는 파일은 백업에 들어갈 수 없다.
            }
        }
        return excluded;
    }

    /**
     * PKCS12 또는 JKS 에서 지정한 별칭의 개인키를 읽는다. 별칭을 생략하면 첫 개인키를 쓴다.
     *
     * @param config 서버 기동 설정
     * @param path 키 저장소 경로
     * @return 검증한 개인키와 인증서 체인
     * @throws IOException 저장소, 비밀번호 또는 키가 올바르지 않은 경우
     */
    private static KeyStore.PrivateKeyEntry fromStore(ServerConfig config, Path path) throws IOException {
        String type = config.getProperty(STORE_TYPE);
        if (type == null) {
            type = path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jks") ? "JKS" : "PKCS12";
        }
        type = type.trim().toUpperCase(Locale.ROOT);
        if (!"JKS".equals(type) && !"PKCS12".equals(type)) {
            throw failure(STORE_TYPE, path, "키 저장소 형식은 PKCS12 또는 JKS 여야 합니다.");
        }
        String configuredPassword = config.getProperty(STORE_PASSWORD);
        if (configuredPassword == null) {
            throw failure(STORE_PASSWORD, path, "키 저장소 비밀번호를 설정해 주세요.");
        }
        char[] storePassword = configuredPassword.toCharArray();
        String configuredKeyPassword = config.getProperty(KEY_PASSWORD);
        char[] keyPassword = configuredKeyPassword == null ? storePassword : configuredKeyPassword.toCharArray();
        try {
            KeyStore store = KeyStore.getInstance(type);
            try (InputStream in = Files.newInputStream(path)) {
                store.load(in, storePassword);
            } catch (IOException | GeneralSecurityException e) {
                throw failure(STORE + ", " + STORE_PASSWORD, path, "키 저장소의 파일 형식과 비밀번호를 확인해 주세요.");
            }
            String alias = config.getProperty(KEY_ALIAS);
            if (alias == null) {
                for (String candidate : java.util.Collections.list(store.aliases())) {
                    if (store.entryInstanceOf(candidate, KeyStore.PrivateKeyEntry.class)) {
                        alias = candidate;
                        break;
                    }
                }
            }
            if (alias == null || !store.entryInstanceOf(alias.trim(), KeyStore.PrivateKeyEntry.class)) {
                throw failure(KEY_ALIAS, path, "키 저장소에서 사용할 개인키 항목을 찾을 수 없습니다.");
            }
            Key key;
            try {
                key = store.getKey(alias.trim(), keyPassword);
            } catch (GeneralSecurityException e) {
                throw failure(KEY_PASSWORD, path, "개인키를 열 수 없습니다. 개인키 비밀번호를 확인해 주세요.");
            }
            if (!(key instanceof PrivateKey)) {
                throw failure(KEY_ALIAS, path, "선택한 항목에 개인키가 없습니다.");
            }
            Certificate[] storedChain = store.getCertificateChain(alias.trim());
            List<X509Certificate> chain = new ArrayList<X509Certificate>();
            if (storedChain != null) {
                for (Certificate item : storedChain) {
                    if (!(item instanceof X509Certificate)) {
                        throw failure(STORE, path, "X.509 인증서가 필요합니다.");
                    }
                    chain.add((X509Certificate) item);
                }
            }
            return checkedEntry((PrivateKey) key, chain, STORE, path, STORE, path);
        } catch (GeneralSecurityException e) {
            throw failure(STORE, path, "키 저장소를 사용할 수 없습니다.");
        } finally {
            Arrays.fill(storePassword, '\0');
            Arrays.fill(keyPassword, '\0');
        }
    }

    /**
     * PEM 서버 인증서, 개인키 및 선택한 중간 인증서 파일에서 TLS 항목을 만든다.
     *
     * @param config 서버 기동 설정
     * @param path 서버 인증서 파일 경로
     * @return 검증한 개인키와 인증서 체인
     * @throws IOException 파일 누락, 잘못된 형식 또는 키 불일치가 있는 경우
     */
    private static KeyStore.PrivateKeyEntry fromPem(ServerConfig config, Path path) throws IOException {
        List<X509Certificate> chain = readCertificates(CERT, path);
        String chainSetting = CERT;
        Path chainPath = path;
        if (config.getProperty(CHAIN) != null) {
            chainSetting = CHAIN;
            chainPath = resolve(config, CHAIN);
            for (X509Certificate item : readCertificates(CHAIN, chainPath)) {
                if (!chain.contains(item)) {
                    chain.add(item);
                }
            }
        }
        Path keyPath = resolve(config, KEY);
        String pem;
        try {
            pem = new String(Files.readAllBytes(keyPath), StandardCharsets.US_ASCII);
        } catch (IOException e) {
            throw failure(KEY, keyPath, "PEM 개인키 파일을 읽을 수 없습니다.");
        }
        PrivateKey key;
        try {
            key = PemKey.parse(pem, chain.get(0).getPublicKey());
        } catch (GeneralSecurityException e) {
            throw failure(KEY, keyPath, "PEM 개인키 형식이나 키 종류를 확인해 주세요. 암호화된 키는 openssl pkcs8 -topk8 -nocrypt 로 변환해 주세요.");
        }
        return checkedEntry(key, chain, KEY, keyPath, chainSetting, chainPath);
    }

    /**
     * PEM 파일의 인증서 블록들을 파일에 적힌 순서대로 읽는다.
     *
     * @param setting 이 파일에 해당하는 설정 키
     * @param file PEM 파일 경로
     * @return 한 개 이상의 인증서 목록
     * @throws IOException 파일을 읽을 수 없거나 형식이 잘못된 경우
     */
    private static List<X509Certificate> readCertificates(String setting, Path file) throws IOException {
        try {
            String pem = new String(Files.readAllBytes(file), StandardCharsets.US_ASCII);
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            Matcher matcher = CERT_BLOCK.matcher(pem);
            List<X509Certificate> certificates = new ArrayList<X509Certificate>();
            int end = 0;
            while (matcher.find()) {
                if (!pem.substring(end, matcher.start()).trim().isEmpty()) {
                    throw new CertificateException();
                }
                byte[] encoded = Base64.getDecoder().decode(matcher.group(1).replaceAll("\\s+", ""));
                ByteArrayInputStream data = new ByteArrayInputStream(encoded);
                X509Certificate certificate = (X509Certificate) factory.generateCertificate(data);
                if (data.available() != 0) {
                    throw new CertificateException();
                }
                certificates.add(certificate);
                end = matcher.end();
            }
            if (certificates.isEmpty() || !pem.substring(end).trim().isEmpty()) {
                throw new CertificateException();
            }
            return certificates;
        } catch (IOException | CertificateException | IllegalArgumentException e) {
            throw failure(setting, file, "PEM 인증서 파일을 읽을 수 없습니다. X.509 PEM 블록과 파일 형식을 확인해 주세요.");
        }
    }

    /**
     * 개인키가 첫 인증서와 짝을 이루고 체인이 발급 순서와 서명 검증을 만족하는지 확인한다.
     *
     * @param key 서버 개인키
     * @param chain 서버 인증서가 맨 앞인 인증서 목록
     * @param keySetting 키에 해당하는 설정 키
     * @param keyPath 키 파일 경로
     * @param chainSetting 체인에 해당하는 설정 키
     * @param chainPath 체인 파일 경로
     * @return TLS 설정에 쓸 키 항목
     * @throws IOException 키 또는 체인을 사용할 수 없는 경우
     */
    private static KeyStore.PrivateKeyEntry checkedEntry(PrivateKey key, List<X509Certificate> chain,
            String keySetting, Path keyPath, String chainSetting, Path chainPath) throws IOException {
        if (chain.isEmpty()) {
            throw failure(chainSetting, chainPath, "서버 인증서가 없습니다.");
        }
        X509Certificate leaf = chain.get(0);
        try {
            Signature signature = Signature.getInstance(signatureAlgorithm(key.getAlgorithm()));
            byte[] proof = "GitCafe TLS key check".getBytes(StandardCharsets.US_ASCII);
            signature.initSign(key);
            signature.update(proof);
            byte[] signed = signature.sign();
            signature.initVerify(leaf.getPublicKey());
            signature.update(proof);
            if (!signature.verify(signed)) {
                throw new GeneralSecurityException();
            }
        } catch (GeneralSecurityException e) {
            throw failure(keySetting, keyPath, "개인키와 서버 인증서가 짝이 맞지 않거나 키 알고리즘을 지원하지 않습니다.");
        }
        try {
            List<String> usage = leaf.getExtendedKeyUsage();
            if (usage != null && !usage.contains("1.3.6.1.5.5.7.3.1") && !usage.contains("2.5.29.37.0")) {
                throw failure(chainSetting, chainPath, "서버 인증 용도가 허용된 인증서가 필요합니다.");
            }
            for (int i = 1; i < chain.size(); i++) {
                X509Certificate child = chain.get(i - 1);
                X509Certificate issuer = chain.get(i);
                if (!child.getIssuerX500Principal().equals(issuer.getSubjectX500Principal())
                        || issuer.getBasicConstraints() < 0 || child.equals(issuer)) {
                    throw new CertificateException();
                }
                child.verify(issuer.getPublicKey());
            }
        } catch (GeneralSecurityException e) {
            throw failure(chainSetting, chainPath, "인증서 체인의 순서 또는 발급자 서명이 올바르지 않습니다.");
        }
        for (X509Certificate item : chain) {
            try {
                item.checkValidity();
            } catch (CertificateExpiredException e) {
                LOG.warning("SSL 인증서가 만료되었습니다. (" + chainPath + ", " + item.getNotAfter().toInstant() + ")");
            } catch (CertificateNotYetValidException e) {
                LOG.warning("SSL 인증서의 유효 기간이 아직 시작되지 않았습니다. (" + chainPath + ", "
                        + item.getNotBefore().toInstant() + ")");
            }
        }
        return new KeyStore.PrivateKeyEntry(key, chain.toArray(new X509Certificate[0]));
    }

    /**
     * 개인키 보유 여부를 확인하는 데 쓸 서명 알고리즘 이름을 정한다.
     *
     * @param keyAlgorithm 개인키 알고리즘
     * @return 서명 알고리즘
     */
    private static String signatureAlgorithm(String keyAlgorithm) {
        switch (keyAlgorithm) {
            case "RSA": return "SHA256withRSA";
            case "EC": return "SHA256withECDSA";
            case "DSA": return "SHA256withDSA";
            default: return keyAlgorithm;
        }
    }

    /**
     * 비밀번호나 라이브러리 예외의 원문을 노출하지 않는 기동 오류를 만든다.
     *
     * @param setting 관련 설정 키
     * @param path 관련 파일
     * @param message 확인할 문제
     * @return 기동 오류
     */
    private static IOException failure(String setting, Path path, String message) {
        return new IOException(setting + " (" + path + "): " + message);
    }

    /**
     * HTTPS 소켓을 만드는 데 사용할 실행 환경을 반환한다.
     *
     * @return JSSE 실행 환경
     */
    public SSLContext getContext() {
        return context;
    }

    /**
     * 관리 화면에 표시할 인증서의 공통 이름을 반환한다.
     *
     * @return 공통 이름(CN). 없으면 전체 주체 이름.
     */
    public String getSubject() {
        String subject = certificate.getSubjectX500Principal().getName();
        try {
            for (Rdn rdn : new LdapName(subject).getRdns()) {
                if ("CN".equalsIgnoreCase(rdn.getType())) {
                    return String.valueOf(rdn.getValue());
                }
            }
        } catch (InvalidNameException e) {
            return subject;
        }
        return subject;
    }

    /**
     * 관리 화면에 표시할 서버 인증서 만료 시각을 반환한다.
     *
     * @return 만료 시각
     */
    public Instant getExpiresAt() {
        return certificate.getNotAfter().toInstant();
    }

    /**
     * 서버 인증서가 자신의 공개키로 검증되는 자체 서명 인증서인지 확인한다.
     *
     * @return 자체 서명 인증서이면 true
     */
    public boolean isSelfSigned() {
        if (!certificate.getSubjectX500Principal().equals(certificate.getIssuerX500Principal())) {
            return false;
        }
        try {
            certificate.verify(certificate.getPublicKey());
            return true;
        } catch (GeneralSecurityException e) {
            return false;
        }
    }
}
