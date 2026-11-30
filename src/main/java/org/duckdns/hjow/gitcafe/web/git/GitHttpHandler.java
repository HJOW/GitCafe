package org.duckdns.hjow.gitcafe.web.git;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.sql.Connection;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReadWriteLock;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.db.RepoDao;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.git.RepoStorage;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.log.LogLevel;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.repo.RepoAccess;
import org.duckdns.hjow.gitcafe.repo.RepoRole;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.PacketLineOut;
import org.eclipse.jgit.transport.ReceiveCommand;
import org.eclipse.jgit.transport.ReceivePack;
import org.eclipse.jgit.transport.RefAdvertiser.PacketLineOutRefAdvertiser;
import org.eclipse.jgit.transport.UploadPack;

/**
 * 인증된 Git Smart HTTP 요청의 권한을 확인하고 참조 광고, fetch, push 를 JGit 으로 처리한다.
 * 각 요청에서 저장소를 열고 닫으며, pack 은 HTTP 스트림으로 전송한다.
 */
public final class GitHttpHandler implements HttpHandler {

    /** 읽기 서비스 이름. */
    public static final String UPLOAD = "git-upload-pack";

    /** 쓰기 서비스 이름. */
    public static final String RECEIVE = "git-receive-pack";

    /** 저장소를 찾을 수 없을 때 git 클라이언트에 보낼 안내 문구 키. */
    private static final String REPO_NOT_FOUND = "git.repoNotFound";

    /** 저장소 고유ID 에 붙는 URL 접미어. */
    private static final String REPO_SUFFIX = ".git";

    /** DB, 저장소, 로그를 가져오는 실행 환경. */
    private final GitCafeContext context;

    /**
     * Git Smart HTTP 핸들러를 만든다.
     *
     * @param context GitCafe 실행 환경
     */
    public GitHttpHandler(GitCafeContext context) {
        this.context = context;
    }

    /**
     * Git 서비스와 저장소를 찾아 권한을 검사한 뒤 광고 또는 pack 전송을 실행한다.
     *
     * @param request Git 인증을 통과한 요청. 경로에 repo 변수가 있어야 한다.
     * @param response Git 프로토콜 응답
     * @throws Exception 요청이나 권한이 올바르지 않거나 DB 또는 전송 처리에 실패한 경우
     */
    @Override
    public void handle(HttpRequest request, HttpResponse response) throws Exception {
        String name = request.getPathVariable("repo");
        String repoId = name.endsWith(REPO_SUFFIX) ? name.substring(0, name.length() - REPO_SUFFIX.length()) : null;
        if (!Validators.isValidRepoId(repoId)) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, REPO_NOT_FOUND);
        }
        boolean advertise = !request.getMethod().equals("POST");
        String service = advertise ? requestedService(request) : request.getPathSegments().get(2);
        boolean push = RECEIVE.equals(service);
        User user = (User) request.getAttribute(GitAuthFilter.ATTR_GIT_USER);
        String ip = request.getRemoteAddress();
        RepoStorage storage = context.getRepoStorage();
        ReadWriteLock access = storage.lockFor(repoId);
        Lock lock = push && !advertise ? access.writeLock() : access.readLock();
        lock.lockInterruptibly();
        try {
            RepoInfo repo;
            RepoRole role;
            try (Connection conn = context.getDatabase().getConnection()) {
                repo = RepoDao.findByRepoId(conn, repoId);
                if (repo == null) {
                    throw HttpException.localized(HttpStatus.NOT_FOUND, REPO_NOT_FOUND);
                }
                if (!push && !UPLOAD.equals(service)) {
                    throw HttpException.localized(HttpStatus.FORBIDDEN, "git.unsupportedService");
                }
                role = RepoAccess.roleOf(conn, repo, user);
            }
            String operation = service + (advertise ? " 광고" : "") + " (" + repo.getRepoId() + ")";
            if (!(push ? role.canPush() : role.canRead())) {
                context.getDbLogger().warn(LogType.GIT, user.getUserId(), ip, "Git 요청 거부: " + operation);
                throw HttpException.localized(HttpStatus.FORBIDDEN, "git.forbidden");
            }
            String mediaType = "application/x-" + service;
            if (!advertise && !(mediaType + "-request").equalsIgnoreCase(request.getContentType())) {
                throw HttpException.localized(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "git.unsupportedContentType");
            }
            try (Repository repository = storage.open(repo.getRepoId())) {
                if (advertise) {
                    response.setHeader("Content-Type", mediaType + "-advertisement");
                    advertise(repository, service, request.getHeader("Git-Protocol"), response.getOutputStream());
                } else {
                    response.setHeader("Content-Type", mediaType + "-result");
                    try (InputStream input = new BufferedInputStream(request.getBodyStream())) {
                        OutputStream output = response.getOutputStream();
                        if (push) {
                            receive(repository, input, output, repo.getRepoId(), user.getUserId(), ip);
                        } else {
                            try (UploadPack upload = new UploadPack(repository)) {
                                upload.setBiDirectionalPipe(false);
                                upload.upload(input, output, null);
                            }
                        }
                    }
                }
            }
            context.getDbLogger().info(LogType.GIT, user.getUserId(), ip, "Git 요청 완료: " + operation);
        } finally {
            lock.unlock();
        }
    }

    /**
     * 참조 광고 요청에서 단일 service 파라미터를 읽는다.
     *
     * @param request 참조 광고 요청
     * @return 요청 서비스. service 가 없거나 파라미터가 여러 개면 null.
     */
    private static String requestedService(HttpRequest request) {
        List<String> values = request.getQueryParams().get("service");
        return request.getQueryParams().size() == 1 && values != null && values.size() == 1 ? values.get(0) : null;
    }

    /**
     * 서비스 이름, 구분 패킷과 JGit 참조 광고를 보낸다. version=1 요청에는 버전 표시를 추가한다.
     *
     * @param repository 열린 저장소
     * @param service 검증한 서비스 이름
     * @param protocol Git-Protocol 헤더. 없으면 null.
     * @param output 응답 스트림
     * @throws IOException 광고를 만들거나 보내지 못한 경우
     */
    private static void advertise(Repository repository, String service, String protocol, OutputStream output)
            throws IOException {
        PacketLineOut packets = new PacketLineOut(output);
        packets.setFlushOnEnd(false);
        packets.writeString("# service=" + service + "\n");
        packets.end();
        if (protocol != null && Arrays.asList(protocol.split(":")).contains("version=1")) {
            packets.writeString("version 1\n");
        }
        PacketLineOutRefAdvertiser refs = new PacketLineOutRefAdvertiser(packets);
        if (RECEIVE.equals(service)) {
            ReceivePack receive = new ReceivePack(repository);
            try {
                receive.setBiDirectionalPipe(false);
                receive.sendAdvertisedRefs(refs);
            } finally {
                receive.getRevWalk().close();
            }
        } else {
            try (UploadPack upload = new UploadPack(repository)) {
                upload.setBiDirectionalPipe(false);
                upload.sendAdvertisedRefs(refs);
            }
        }
    }

    /**
     * push 를 받아 반영하고, 성공한 브랜치로 비어 있는 기본 브랜치를 연결한다.
     *
     * @param repository 쓰기 잠금 안에서 연 저장소
     * @param input Git 요청 본문
     * @param output Git 응답 본문
     * @param repoId DB 에 저장된 고유ID
     * @param userId 인증한 사용자 ID
     * @param ip 요청을 보낸 IP
     * @throws IOException JGit 이 push 를 처리하지 못한 경우
     */
    private void receive(Repository repository, InputStream input, OutputStream output, String repoId,
            String userId, String ip) throws IOException {
        ReceivePack receive = new ReceivePack(repository);
        receive.setBiDirectionalPipe(false);
        receive.setPostReceiveHook((pack, commands) -> {
            try {
                linkUnbornHead(repository, commands);
            } catch (IOException e) {
                context.getDbLogger().error(userId, ip, "push 후 기본 브랜치를 지정하지 못했습니다. (" + repoId + ")", e);
            }
            int requested = pack.getAllCommands().size();
            LogLevel level = commands.size() == requested ? LogLevel.INFO : LogLevel.WARN;
            context.getDbLogger().log(LogType.GIT, level, userId, ip, "Git push 결과 (" + repoId + "): "
                    + commands.size() + "/" + requested + "개 참조 반영", null);
        });
        receive.receive(input, output, null);
    }

    /**
     * HEAD 가 가리키는 브랜치에 커밋이 아직 없으면 push 로 반영된 첫 브랜치를 가리키게 한다.
     * HEAD 가 이미 유효한 경우와 태그만 push 한 경우에는 그대로 둔다.
     *
     * @param repository 쓰기 잠금 안에서 연 저장소
     * @param commands JGit 이 성공으로 처리한 참조 변경 목록
     * @throws IOException HEAD 를 읽거나 연결하지 못한 경우
     */
    private static void linkUnbornHead(Repository repository, Collection<ReceiveCommand> commands) throws IOException {
        for (ReceiveCommand command : commands) {
            String branch = command.getRefName();
            if (!branch.startsWith(Constants.R_HEADS) || command.getType() == ReceiveCommand.Type.DELETE) {
                continue;
            }
            Ref head = repository.exactRef(Constants.HEAD);
            if (head != null && head.isSymbolic() && head.getObjectId() == null) {
                RefUpdate.Result result = repository.updateRef(Constants.HEAD, true).link(branch);
                if (result != RefUpdate.Result.NEW && result != RefUpdate.Result.FORCED
                        && result != RefUpdate.Result.NO_CHANGE) {
                    throw new IOException("HEAD 연결 실패: " + result);
                }
            }
            return;
        }
    }
}
