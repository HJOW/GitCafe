package org.duckdns.hjow.gitcafe.git;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;

/**
 * 저장소의 기본 브랜치(HEAD) 내용을 읽어 저장소 페이지에 보여주기 위한 읽기 전용 기능 모음.
 *
 * <p>사용법</p>
 * <ol>
 *   <li>{@link #resolveHead(Repository)} 로 보여줄 커밋을 정한다. null 이면 아직 커밋이 없는 빈 저장소이다.</li>
 *   <li>폴더는 {@link #list(Repository, Head, String)}, 파일은 {@link #read(Repository, Head, String, int)} 로 읽는다.
 *       경로는 저장소 최상위 기준이며 "/" 로 구분하고, 앞에 "/" 를 붙이지 않는다. (최상위는 빈 문자열)</li>
 * </ol>
 *
 * <p>HEAD 가 가리키는 브랜치가 아직 없으면(예: 기본 브랜치는 main 인데 master 만 push 한 경우)
 * main, master, 그 밖의 첫 브랜치 순서로 대신 보여준다.</p>
 */
public final class RepoBrowser {

    /** 화면에 내용을 보여주는 파일의 최대 크기. 이보다 크면 내용 대신 안내 문구를 보여준다. (1MB) */
    public static final int MAX_VIEW_BYTES = 1024 * 1024;

    /** HEAD 가 비어 있을 때 대신 찾아보는 브랜치. 앞의 것이 우선이다. */
    private static final String[] FALLBACK_BRANCHES = {"refs/heads/main", "refs/heads/master"};

    /** UTF-8 이 아닌 텍스트를 읽을 때 시도하는 문자셋 이름. (한국어 Windows 의 기본 문자셋) */
    private static final String KOREAN_CHARSET = "MS949";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private RepoBrowser() {
    }

    /**
     * 경로가 가리키는 항목의 종류.
     */
    public enum EntryType {

        /** 폴더. */
        DIRECTORY,

        /** 일반 파일 (실행 파일 포함). */
        FILE,

        /** 심볼릭 링크. 내용은 링크 대상 경로이다. */
        SYMLINK,

        /** 서브모듈. 이 저장소 안에 내용이 없다. */
        SUBMODULE
    }

    /**
     * 화면에 보여줄 브랜치와 그 최신 커밋을 찾는다.
     *
     * @param repo 열린 저장소
     * @return 브랜치와 최신 커밋. 커밋이 하나도 없으면 null.
     * @throws IOException 저장소를 읽지 못한 경우
     */
    public static Head resolveHead(Repository repo) throws IOException {
        Ref ref = repo.exactRef(Constants.HEAD);
        if (ref == null || ref.getObjectId() == null) {
            ref = null;
            for (String name : FALLBACK_BRANCHES) {
                Ref candidate = repo.exactRef(name);
                if (candidate != null && candidate.getObjectId() != null) {
                    ref = candidate;
                    break;
                }
            }
            if (ref == null) {
                List<Ref> branches = new ArrayList<Ref>(repo.getRefDatabase().getRefsByPrefix(Constants.R_HEADS));
                Collections.sort(branches, (a, b) -> a.getName().compareTo(b.getName()));
                for (Ref candidate : branches) {
                    if (candidate.getObjectId() != null) {
                        ref = candidate;
                        break;
                    }
                }
            }
            if (ref == null) {
                return null;
            }
        }
        String branch = Repository.shortenRefName(ref.isSymbolic() ? ref.getTarget().getName() : ref.getName());
        try (RevWalk walk = new RevWalk(repo)) {
            RevCommit commit = walk.parseCommit(ref.getObjectId());
            return new Head(branch, commit.getId().copy(), commit.getTree().getId().copy(), commit.getShortMessage(),
                    commit.getAuthorIdent().getName(), commit.getAuthorIdent().getWhen());
        }
    }

    /**
     * 경로가 가리키는 항목의 종류를 알아낸다.
     *
     * @param repo 열린 저장소
     * @param head 보여줄 커밋
     * @param path 경로 (최상위는 빈 문자열)
     * @return 항목 종류. 없는 경로이면 null.
     * @throws IOException 저장소를 읽지 못한 경우
     */
    public static EntryType typeOf(Repository repo, Head head, String path) throws IOException {
        if (path.isEmpty()) {
            return EntryType.DIRECTORY;
        }
        try (TreeWalk walk = TreeWalk.forPath(repo, path, head.getTreeId())) {
            return walk == null ? null : typeOf(walk.getFileMode(0));
        }
    }

    /**
     * 폴더 안의 항목 목록을 반환한다. 폴더가 먼저, 그다음 파일이 나오며 각각 이름 순서이다.
     *
     * @param repo 열린 저장소
     * @param head 보여줄 커밋
     * @param path 폴더 경로 (최상위는 빈 문자열)
     * @return 항목 목록. 경로가 없거나 폴더가 아니면 null.
     * @throws IOException 저장소를 읽지 못한 경우
     */
    public static List<TreeItem> list(Repository repo, Head head, String path) throws IOException {
        ObjectId treeId;
        if (path.isEmpty()) {
            treeId = head.getTreeId();
        } else {
            try (TreeWalk walk = TreeWalk.forPath(repo, path, head.getTreeId())) {
                if (walk == null || typeOf(walk.getFileMode(0)) != EntryType.DIRECTORY) {
                    return null;
                }
                treeId = walk.getObjectId(0);
            }
        }
        List<TreeItem> items = new ArrayList<TreeItem>();
        try (TreeWalk walk = new TreeWalk(repo)) {
            walk.addTree(treeId);
            walk.setRecursive(false);
            while (walk.next()) {
                String name = walk.getNameString();
                items.add(new TreeItem(name, path.isEmpty() ? name : path + "/" + name, typeOf(walk.getFileMode(0))));
            }
        }
        Collections.sort(items, (a, b) -> {
            boolean aDir = a.getType() == EntryType.DIRECTORY;
            boolean bDir = b.getType() == EntryType.DIRECTORY;
            if (aDir != bDir) {
                return aDir ? -1 : 1;
            }
            return a.getName().compareTo(b.getName());
        });
        return items;
    }

    /**
     * 파일(또는 심볼릭 링크)의 내용을 읽는다. 최대 크기를 넘으면 내용은 읽지 않고 크기만 알려준다.
     *
     * @param repo     열린 저장소
     * @param head     보여줄 커밋
     * @param path     파일 경로
     * @param maxBytes 읽을 최대 크기 (바이트)
     * @return 파일 내용. 경로가 없거나 파일이 아니면 null.
     * @throws IOException 저장소를 읽지 못한 경우
     */
    public static FileContent read(Repository repo, Head head, String path, int maxBytes) throws IOException {
        if (path.isEmpty()) {
            return null;
        }
        try (TreeWalk walk = TreeWalk.forPath(repo, path, head.getTreeId())) {
            if (walk == null) {
                return null;
            }
            EntryType type = typeOf(walk.getFileMode(0));
            if (type != EntryType.FILE && type != EntryType.SYMLINK) {
                return null;
            }
            ObjectLoader loader = repo.open(walk.getObjectId(0), Constants.OBJ_BLOB);
            long size = loader.getSize();
            if (size > maxBytes) {
                return new FileContent(path, type, size, null, false);
            }
            byte[] bytes = loader.getBytes();
            return new FileContent(path, type, size, bytes, RawText.isBinary(bytes));
        }
    }

    /**
     * 텍스트 파일의 바이트를 문자열로 바꾼다. UTF-8 로 먼저 읽고, UTF-8 이 아니면 한국어 Windows 문자셋(MS949)으로 읽는다.
     * 맨 앞의 UTF-8 BOM 은 지운다.
     *
     * @param bytes 파일 내용
     * @return 문자열
     */
    public static String decodeText(byte[] bytes) {
        int offset = bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF ? 3 : 0;
        ByteBuffer buffer = ByteBuffer.wrap(bytes, offset, bytes.length - offset);
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(buffer).toString();
        } catch (CharacterCodingException e) {
            Charset fallback = Charset.isSupported(KOREAN_CHARSET) ? Charset.forName(KOREAN_CHARSET) : StandardCharsets.UTF_8;
            return new String(bytes, offset, bytes.length - offset, fallback);
        }
    }

    /**
     * git 파일 모드를 항목 종류로 바꾼다.
     *
     * @param mode git 파일 모드
     * @return 항목 종류
     */
    private static EntryType typeOf(FileMode mode) {
        if (mode == FileMode.TREE) {
            return EntryType.DIRECTORY;
        }
        if (mode == FileMode.GITLINK) {
            return EntryType.SUBMODULE;
        }
        if (mode == FileMode.SYMLINK) {
            return EntryType.SYMLINK;
        }
        return EntryType.FILE;
    }

    /**
     * 화면에 보여줄 브랜치와 그 최신 커밋의 정보.
     */
    public static final class Head {

        /** 브랜치 이름 (예: main). */
        private final String branch;

        /** 최신 커밋 ID. */
        private final ObjectId commitId;

        /** 최신 커밋의 최상위 트리 ID. */
        private final ObjectId treeId;

        /** 커밋 메시지의 첫 줄. */
        private final String shortMessage;

        /** 작성자 이름. */
        private final String authorName;

        /** 작성 일시. */
        private final Date when;

        /**
         * 정보를 만든다.
         *
         * @param branch       브랜치 이름
         * @param commitId     커밋 ID
         * @param treeId       최상위 트리 ID
         * @param shortMessage 커밋 메시지 첫 줄
         * @param authorName   작성자 이름
         * @param when         작성 일시
         */
        Head(String branch, ObjectId commitId, ObjectId treeId, String shortMessage, String authorName, Date when) {
            this.branch = branch;
            this.commitId = commitId;
            this.treeId = treeId;
            this.shortMessage = shortMessage;
            this.authorName = authorName;
            this.when = when;
        }

        /**
         * 브랜치 이름을 반환한다.
         *
         * @return 브랜치 이름
         */
        public String getBranch() {
            return branch;
        }

        /**
         * 커밋 ID 를 반환한다.
         *
         * @return 커밋 ID
         */
        public ObjectId getCommitId() {
            return commitId;
        }

        /**
         * 짧은 커밋 ID (앞 7자리)를 반환한다.
         *
         * @return 짧은 커밋 ID
         */
        public String getShortId() {
            return commitId.abbreviate(7).name();
        }

        /**
         * 최상위 트리 ID 를 반환한다.
         *
         * @return 트리 ID
         */
        public ObjectId getTreeId() {
            return treeId;
        }

        /**
         * 커밋 메시지의 첫 줄을 반환한다.
         *
         * @return 메시지 첫 줄
         */
        public String getShortMessage() {
            return shortMessage;
        }

        /**
         * 작성자 이름을 반환한다.
         *
         * @return 작성자 이름
         */
        public String getAuthorName() {
            return authorName;
        }

        /**
         * 작성 일시를 반환한다.
         *
         * @return 작성 일시
         */
        public Date getWhen() {
            return when;
        }
    }

    /**
     * 폴더 안의 항목 하나.
     */
    public static final class TreeItem {

        /** 이름. */
        private final String name;

        /** 저장소 최상위 기준 경로. */
        private final String path;

        /** 항목 종류. */
        private final EntryType type;

        /**
         * 항목을 만든다.
         *
         * @param name 이름
         * @param path 경로
         * @param type 종류
         */
        TreeItem(String name, String path, EntryType type) {
            this.name = name;
            this.path = path;
            this.type = type;
        }

        /**
         * 이름을 반환한다.
         *
         * @return 이름
         */
        public String getName() {
            return name;
        }

        /**
         * 저장소 최상위 기준 경로를 반환한다.
         *
         * @return 경로
         */
        public String getPath() {
            return path;
        }

        /**
         * 항목 종류를 반환한다.
         *
         * @return 종류
         */
        public EntryType getType() {
            return type;
        }
    }

    /**
     * 파일 내용과 크기, 바이너리 여부.
     */
    public static final class FileContent {

        /** 파일 경로. */
        private final String path;

        /** 항목 종류 (파일 또는 심볼릭 링크). */
        private final EntryType type;

        /** 파일 크기 (바이트). */
        private final long size;

        /** 내용. 최대 크기를 넘어 읽지 않았으면 null. */
        private final byte[] bytes;

        /** 바이너리 파일이면 true. */
        private final boolean binary;

        /**
         * 파일 내용을 만든다.
         *
         * @param path   경로
         * @param type   종류
         * @param size   크기
         * @param bytes  내용. 읽지 않았으면 null.
         * @param binary 바이너리 여부
         */
        FileContent(String path, EntryType type, long size, byte[] bytes, boolean binary) {
            this.path = path;
            this.type = type;
            this.size = size;
            this.bytes = bytes;
            this.binary = binary;
        }

        /**
         * 파일 경로를 반환한다.
         *
         * @return 경로
         */
        public String getPath() {
            return path;
        }

        /**
         * 항목 종류를 반환한다.
         *
         * @return 파일 또는 심볼릭 링크
         */
        public EntryType getType() {
            return type;
        }

        /**
         * 파일 크기를 반환한다.
         *
         * @return 크기 (바이트)
         */
        public long getSize() {
            return size;
        }

        /**
         * 내용을 반환한다.
         *
         * @return 내용. 최대 크기를 넘어 읽지 않았으면 null.
         */
        public byte[] getBytes() {
            return bytes;
        }

        /**
         * 최대 크기를 넘어 내용을 읽지 않았는지 확인한다.
         *
         * @return 너무 커서 읽지 않았으면 true
         */
        public boolean isTooLarge() {
            return bytes == null;
        }

        /**
         * 바이너리 파일인지 확인한다.
         *
         * @return 바이너리이면 true
         */
        public boolean isBinary() {
            return binary;
        }
    }
}
