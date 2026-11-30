package org.duckdns.hjow.gitcafe.config;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 암호화하지 않은 PEM 개인키를 Java 표준 키 객체로 읽는다.
 */
final class PemKey {

    /** BEGIN 과 END 의 이름이 같은 PEM 개인키 블록. */
    private static final Pattern BLOCK = Pattern.compile(
            "-----BEGIN ([A-Z0-9 ]+)-----\\s+([A-Za-z0-9+/=\\s]+)-----END \\1-----");

    /**
     * 인스턴스를 만들지 않는다.
     */
    private PemKey() {
    }

    /**
     * PKCS#8 키를 읽거나 기존 RSA/EC 키를 PKCS#8 로 감싼다.
     *
     * @param pem 개인키 파일 내용
     * @param publicKey 서버 인증서의 공개키. 기존 형식의 알고리즘 매개변수를 정하는 데 쓴다.
     * @return Java 개인키
     * @throws GeneralSecurityException 지원하지 않는 형식이거나 키를 읽을 수 없는 경우
     */
    static PrivateKey parse(String pem, PublicKey publicKey) throws GeneralSecurityException {
        if (pem.contains("ENCRYPTED PRIVATE KEY") || pem.contains("Proc-Type: 4,ENCRYPTED")) {
            throw new InvalidKeySpecException("암호화된 PEM 개인키는 지원하지 않습니다. openssl pkcs8 -topk8 -nocrypt 로 변환해 주세요.");
        }
        Matcher block = BLOCK.matcher(pem.trim());
        if (!block.matches()) {
            throw new InvalidKeySpecException("PEM 개인키 한 개가 필요합니다.");
        }
        String algorithm = publicKey.getAlgorithm();
        byte[] raw = null;
        byte[] wrapped = null;
        byte[] legacyKey = null;
        try {
            raw = Base64.getDecoder().decode(block.group(2).replaceAll("\\s+", ""));
            String label = block.group(1);
            if ("PRIVATE KEY".equals(label)) {
                return KeyFactory.getInstance(algorithm).generatePrivate(new PKCS8EncodedKeySpec(raw));
            }
            if (!("RSA PRIVATE KEY".equals(label) && "RSA".equals(algorithm))
                    && !("EC PRIVATE KEY".equals(label) && "EC".equals(algorithm))) {
                throw new InvalidKeySpecException("PEM 개인키 형식이 지원되지 않거나 인증서의 키 종류와 다릅니다.");
            }
            ByteBuffer publicInfo = ByteBuffer.wrap(publicKey.getEncoded());
            int publicInfoEnd = derEnd(publicInfo, 0x30);
            int start = publicInfo.position();
            int end = derEnd(publicInfo, 0x30);
            if (end >= publicInfoEnd) {
                throw new InvalidKeySpecException("인증서 공개키의 알고리즘 정보를 읽을 수 없습니다.");
            }
            // SEC1 의 곡선 정보는 생략될 수 있다. 인증서의 AlgorithmIdentifier 에서 가져온다.
            byte[] algorithmIdentifier = Arrays.copyOfRange(publicInfo.array(), start, end);
            legacyKey = der(0x04, raw);
            wrapped = der(0x30, new byte[] {0x02, 0x01, 0x00}, algorithmIdentifier, legacyKey);
            return KeyFactory.getInstance(algorithm).generatePrivate(new PKCS8EncodedKeySpec(wrapped));
        } catch (IllegalArgumentException e) {
            throw new InvalidKeySpecException("PEM 개인키의 Base64 데이터가 올바르지 않습니다.");
        } finally {
            if (raw != null) {
                Arrays.fill(raw, (byte) 0);
            }
            if (wrapped != null) {
                Arrays.fill(wrapped, (byte) 0);
            }
            if (legacyKey != null) {
                Arrays.fill(legacyKey, (byte) 0);
            }
        }
    }

    /**
     * DER 태그와 길이를 읽어 본문 시작으로 이동하고 이 항목의 끝을 돌려준다.
     *
     * @param input DER 데이터
     * @param tag 기대하는 태그
     * @return 항목 끝의 위치
     * @throws InvalidKeySpecException 태그나 길이가 올바르지 않은 경우
     */
    private static int derEnd(ByteBuffer input, int tag) throws InvalidKeySpecException {
        if (input.remaining() < 2 || (input.get() & 0xff) != tag) {
            throw new InvalidKeySpecException("DER 태그가 올바르지 않습니다.");
        }
        long length = input.get() & 0xff;
        if (length >= 128) {
            int count = (int) length & 0x7f;
            if (count == 0 || count > 4 || count > input.remaining()) {
                throw new InvalidKeySpecException("DER 길이가 올바르지 않습니다.");
            }
            length = 0;
            for (int i = 0; i < count; i++) {
                length = (length << 8) | (input.get() & 0xff);
            }
        }
        if (length > input.remaining()) {
            throw new InvalidKeySpecException("DER 데이터가 잘렸습니다.");
        }
        return input.position() + (int) length;
    }

    /**
     * 여러 바이트 배열을 하나의 DER 태그와 길이로 감싼다.
     *
     * @param tag DER 태그
     * @param parts 태그 본문을 이루는 바이트 배열들
     * @return 인코딩된 DER 항목
     */
    private static byte[] der(int tag, byte[]... parts) {
        int length = 0;
        for (byte[] part : parts) {
            length += part.length;
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream(length + 6);
        output.write(tag);
        if (length < 128) {
            output.write(length);
        } else {
            int count = (Integer.SIZE - Integer.numberOfLeadingZeros(length) + 7) / 8;
            output.write(0x80 | count);
            for (int i = count - 1; i >= 0; i--) {
                output.write((length >>> (8 * i)) & 0xff);
            }
        }
        for (byte[] part : parts) {
            output.write(part, 0, part.length);
        }
        return output.toByteArray();
    }
}
