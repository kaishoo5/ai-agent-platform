package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatRequest;
import com.agent.aiagent.domain.memory.service.ProjectMemoryService;
import com.agent.aiagent.domain.rag.service.ProjectRagAccess;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/** Server-owned capability snapshot. A model may choose among capabilities, never grant them. */
@Slf4j
public final class ContextToolPolicy {
    public static final Set<String> LOCAL_READ = Set.of("list_files", "search_files", "read_file", "navigate_code",
            "codebase_scan", "find_method", "find_class_references");
    public static final Set<String> LOCAL_WRITE = Set.of("write_file", "ai_edit_code", "ai_edit_method",
            "replace_method", "append_method", "remove_method", "add_import", "add_field", "remove_field");
    public static final Set<String> SOURCE_TOOLS = Set.of("attachment_project_structure",
            "attachment_codebase_overview", "attachment_read_source");

    private static final Pattern PROJECT_FILE = Pattern.compile("(?iu)(프로젝트.{0,12}(?:공용|공유|등록된|업로드한)?\\s*(?:파일|문서|자료)|project (?:shared )?(?:files?|documents?))");
    private static final Pattern ROOM_FILE = Pattern.compile("(?iu)(첨부|업로드|올린 파일|올려준|이 (?:파일|문서|영상|코드|zip)|attached|uploaded|attachment)");
    private static final Pattern SOURCE = Pattern.compile("(?iu)(소스\\s*코드|소스|코드베이스|코드|클래스|메서드|함수|디렉터리|폴더|java 파일|\\.java\\b|\\.tsx?\\b|\\.vue\\b|zip|source code|codebase|class|method|directory|folder)");
    private static final Pattern ACTION = Pattern.compile("(?iu)(분석|조회|읽어|열어|찾아|검색|확인|구조|목록|보여|검토|리뷰|수정|변경|추가|삭제|작성|생성|고쳐|구현|정리|scan|inspect|read|list|search|find|review|edit|modify|fix|implement|write)");
    private static final Pattern MUTATION = Pattern.compile("(?iu)(수정|변경|추가|삭제|작성|생성|고쳐|구현|저장|edit|modify|fix|implement|write|create|delete|remove|append)");
    private static final Pattern LOCAL_TARGET = Pattern.compile("(?iu)(로컬|작업 폴더|작업 디렉터리|워크스페이스|저장소|repo(?:sitory)?|workspace|local|[a-z0-9_-]+\\.(?:java|tsx?|jsx?|vue|py|xml|properties|ya?ml|json|env)\\b|\\.env\\b|파일 목록|파일 경로|소스코드|소스 코드|코드베이스|클래스|메서드|디렉터리 구조)");
    private static final Pattern INTERNAL = Pattern.compile("(?iu)(운영\\s*서버|내부\\s*(?:서버|정책|정보|테스트)|(?:정기\\s*)?배포\\s*일정|개발\\s*(?:항목|규칙|계획)|(?:프로젝트|우리)\\s*(?:의\\s*)?(?:기술\\s*스택|정책|결정|설정|정보)|브랜치\\s*명|기억(?:해달라고|해달라|했던|한|에 저장| 내용|이 뭐|을 알려)|개인\\s*선호|내\\s*선호|이전에 결정|previous(?:ly)? (?:decided|saved)|internal (?:server|policy|information)|release schedule|deployment schedule|my preference)");
    private static final Pattern RECALL = Pattern.compile("(?iu)(뭐였|무엇이었|어떻게.{0,10}(?:했지|하기로)|어떤.{0,10}했지|기억|정했|결정했|지난번|이전에|다음 개발|what was|remember|previously)");
    private static final Pattern PROJECT = Pattern.compile("(?iu)(우리\\s*프로젝트|이\\s*프로젝트|현재\\s*프로젝트|프로젝트|our project|this project)");
    private static final Pattern EXTERNAL = Pattern.compile("(?iu)(?:웹\\s*검색|인터넷(?:에서|으로)?\\s*(?:검색|찾아|조회)|공식\\s*(?:문서|사이트|홈페이지|릴리스)|(?:오늘|내일|현재|이번 주|서울|날씨).{0,20}(?:날씨|뉴스|기온|환율|주가)|(?:최신|최근).{0,35}(?:버전|릴리스|뉴스|정보|검색|업데이트)|(?:날씨|뉴스|환율|주가).{0,20}(?:알려|검색|확인|오늘)|web search|search (?:the )?(?:web|internet)|official (?:docs|documentation)|latest.{0,35}(?:version|release|news)|weather|today.s news)");
    // Explicit opt-outs take precedence over freshness/public-information keywords.
    private static final Pattern WEB_NEGATION = Pattern.compile(
            "(?iu)(?:(?:웹|인터넷|외부|온라인)(?:에서|으로|을|를|의)?\\s*(?:검색|조회|찾아보)?\\s*(?:을|를|은|는)?\\s*(?:하지\\s*(?:말|마|않)|않고|말고|없이|대신|금지|필요\\s*없)|"
                    + "(?:웹|인터넷|외부|온라인)(?:에서|으로)?\\s*검색\\s*(?:안\\s*해|안\\s*하고|생략)|"
                    + "\\b(?:do\\s+not|don['’]t|never)\\s+(?:search|browse|look\\s+up|use)\\s+(?:the\\s+)?(?:web|internet|online|external)|"
                    + "\\b(?:without|no|instead\\s+of)\\s+(?:(?:searching|browsing)\\s+(?:the\\s+)?(?:web|internet)|(?:web|internet|online|external)\\s+(?:search|browsing)))");
    private static final Pattern EXPLICIT_WEB_REQUEST = Pattern.compile(
            "(?iu)(?:웹\\s*검색\\s*(?:해|해줘|해주세요|부탁|하라)|인터넷(?:에서|으로)?[^.!?;\\n]{0,100}(?:검색|찾아|조회)|"
                    + "(?:외부|온라인)\\s*검색\\s*(?:해|부탁)|\\b(?:search|browse)\\s+(?:the\\s+)?(?:web|internet))");
    private static final Pattern ABSOLUTE_WEB_NEGATION = Pattern.compile("(?iu)(절대|어떤 경우에도|무조건|전혀|\\bnever\\b|under no circumstances)");
    private static final Pattern EXTERNAL_FORBIDDEN = Pattern.compile("(?iu)(?:\\b(?:[0-9]{1,3}\\.){3}[0-9]{1,3}\\b|\\b[\\w.-]+\\.(?:local|internal|lan|corp)\\b|api[ _-]?key|password|비밀번호|인증정보|access[ _-]?token|개인키|private key|내부\\s*서버|운영\\s*서버|프로젝트\\s*코드명|승인\\s*번호)");
    private static final Pattern CLAUSES = Pattern.compile("(?:[!?;\\n]+|(?<!\\d)\\.\\s+|\\s+(?:그리고|또한|별도로|추가로|그 다음|and also|then)\\s+|(?<=알려주고|찾아주고|확인하고|검색하고|찾고|계산하고)\\s+)");
    private static final Pattern VIDEO = Pattern.compile("(?iu)(영상|동영상|쇼츠|자막|드라마|gif|비디오|video|shorts|subtitle)");
    private static final Pattern CALCULATE = Pattern.compile("(?iu)(계산|합계|곱하기|나누기|퍼센트|수식|calculate|\\d\\s*[+*/%×÷-]\\s*\\d)");
    private static final Pattern TIME = Pattern.compile("(?iu)(현재\\s*(?:시간|시각|날짜)|지금\\s*몇\\s*시|오늘\\s*(?:날짜|요일)|current time|what time|today.s date)");
    private static final Pattern EXCEL = Pattern.compile("(?iu)(엑셀|xlsx|excel).{0,30}(만들|생성|변환|작성|create|generate)");

    private final boolean memoryLookup;
    private final boolean projectFile;
    private final boolean roomFile;
    private final boolean sourceAnalysis;
    private final boolean localRead;
    private final boolean localWrite;
    private final boolean video;
    private final boolean calculator;
    private final boolean time;
    private final boolean excel;
    private final List<String> externalClauses;
    private final List<String> memoryClauses;
    private final String question;
    private final AtomicInteger modelCalls = new AtomicInteger();
    private final AtomicInteger toolCalls = new AtomicInteger();
    private final AtomicBoolean projectSearchAttempted = new AtomicBoolean();
    private final AtomicBoolean logged = new AtomicBoolean();
    private volatile Set<String> allowed = Set.of();
    private volatile boolean projectSearchBlocked;
    private volatile boolean roomSearchBlocked;

    private ContextToolPolicy(String question, boolean memoryLookup, boolean projectFile, boolean roomFile,
                              boolean sourceAnalysis, boolean localRead, boolean localWrite, boolean video,
                              boolean calculator, boolean time, boolean excel, List<String> externalClauses, List<String> memoryClauses) {
        this.question = question;
        this.memoryLookup = memoryLookup;
        this.projectFile = projectFile;
        this.roomFile = roomFile;
        this.sourceAnalysis = sourceAnalysis;
        this.localRead = localRead;
        this.localWrite = localWrite;
        this.video = video;
        this.calculator = calculator;
        this.time = time;
        this.excel = excel;
        this.externalClauses = List.copyOf(externalClauses);
        this.memoryClauses = List.copyOf(memoryClauses);
    }

    public static ContextToolPolicy from(ChatRequest request, boolean hasFiles, boolean hasCode, boolean hasVideo) {
        String question = request.getMessages() == null ? "" : request.getMessages().stream()
                .filter(m -> m != null && "user".equalsIgnoreCase(m.getRole()))
                .reduce((first, last) -> last).map(m -> m.getContent()).orElse("");
        boolean memory = false, projectFile = false, roomFile = false, source = false, local = false, write = false;
        boolean video = false, calculator = false, time = false, excel = false;
        boolean webOptOut = WEB_NEGATION.matcher(question).find();
        boolean absoluteWebOptOut = webOptOut && ABSOLUTE_WEB_NEGATION.matcher(question).find();
        List<String> external = new ArrayList<>();
        List<String> memoryParts = new ArrayList<>();
        for (String raw : independentClauses(question)) {
            String clause = raw.strip();
            if (clause.isBlank()) continue;
            boolean pf = PROJECT_FILE.matcher(clause).find() && !ProjectRagAccess.explicitlyNotRetrieval(clause);
            boolean rf = ROOM_FILE.matcher(clause).find() && (!pf || clause.matches("(?is).*(채팅방\\s*첨부|채팅방\\s*파일|첨부파일과|첨부파일도|첨부 파일도).*"));
            boolean src = SOURCE.matcher(clause).find() && ACTION.matcher(clause).find();
            boolean localTarget = LOCAL_TARGET.matcher(clause).find();
            boolean negatedWeb = WEB_NEGATION.matcher(clause).find();
            boolean externalRequest = EXTERNAL.matcher(clause).find();
            // A separately stated explicit public search may coexist with an opt-out for
            // another clause. Implicit freshness/weather cues cannot override an opt-out.
            boolean publicSearchAllowed = externalRequest && !negatedWeb && !absoluteWebOptOut
                    && (!webOptOut || EXPLICIT_WEB_REQUEST.matcher(clause).find());
            boolean instructionQuestion = clause.matches("(?is).*(방법|사용법|how to|어떻게.{0,15}(?:할 수|하나요)).*");
            boolean internal = INTERNAL.matcher(clause).find()
                    || (PROJECT.matcher(clause).find() && !instructionQuestion
                        && clause.matches("(?is).*(버전|이름|일정|결정|개발 항목|규칙|기술 스택|사용 중|version|schedule|decision).*"))
                    || (RECALL.matcher(clause).find() && (request.getRagProjectId() != null || PROJECT.matcher(clause).find()));
            boolean localScope = clause.matches("(?is).*(로컬|작업 폴더|워크스페이스|workspace|local|저장소|repository).*");
            boolean explicitLocal = !pf && !rf && localTarget && ACTION.matcher(clause).find()
                    && (!hasCode || localScope) && (!internal || localScope)
                    && !clause.matches("(?is).*(파일.{0,10}(?:읽지|검색하지|열지|조회하지)|접근하지|do not (?:read|search|access)).*");
            // Internal questions do not become file or web requests merely because they mention a project or a technical term.
            boolean recall = internal && !pf && !rf && !explicitLocal;
            memory |= recall;
            if (recall) memoryParts.add(clause);
            projectFile |= pf;
            roomFile |= rf && !recall;
            source |= !recall && !pf && hasCode && (src || rf || PROJECT.matcher(clause).find() && ACTION.matcher(clause).find());
            local |= explicitLocal && !recall && !externalRequest;
            write |= explicitLocal && !recall && !externalRequest && MUTATION.matcher(clause).find()
                    && !clause.matches("(?is).*(방법|어떻게|가능한지|할 수 있|예시|설명|하지 말|하지마|하지 마|how to|example|do not).*");
            video |= VIDEO.matcher(clause).find() && !recall;
            calculator |= CALCULATE.matcher(clause).find() && !recall;
            time |= TIME.matcher(clause).find() && !recall;
            excel |= EXCEL.matcher(clause).find() && !recall;
            if (publicSearchAllowed && !internal && !pf && !rf && !explicitLocal && !clause.matches("(?is).*(우리|현재|내|이)\\s*프로젝트.*|.*(?:our|my|this) project.*")
                    && !EXTERNAL_FORBIDDEN.matcher(clause).find() && !ProjectMemoryService.sensitive(clause)) {
                external.add(clause);
            }
        }
        // Actual attachments support ordinary analysis, but not unsolicited access for a recall/web-only request.
        boolean attachmentAnalysis = hasFiles && !memory && external.isEmpty() && !local && !projectFile
                && (!webOptOut || (request.getFileIds() != null && !request.getFileIds().isEmpty()))
                && !ProjectRagAccess.explicitlyNotRetrieval(question)
                && ((request.getFileIds() != null && !request.getFileIds().isEmpty())
                    || ACTION.matcher(question).find() || VIDEO.matcher(question).find()
                    || question.matches("(?is).*(요약|내용|원문|설명|summary|summarize).*"));
        roomFile |= attachmentAnalysis;
        source |= hasCode && attachmentAnalysis && (SOURCE.matcher(question).find() || PROJECT.matcher(question).find());
        return new ContextToolPolicy(question, memory, projectFile, roomFile, source, local, write,
                video || hasVideo && !memory && external.isEmpty(), calculator, time, excel, external, memoryParts);
    }

    private static List<String> independentClauses(String question) {
        List<String> clauses = new ArrayList<>();
        for (String clause : CLAUSES.split(question)) {
            // A clearly separated public comparison can be searched without sending the private half.
            var join = Pattern.compile("(?iu)(?:이랑|랑|(?:과|와)\\s+|\\s+(?:및|and|versus|vs)\\s+)").matcher(clause);
            boolean separated = false;
            while (join.find()) {
                String before = clause.substring(0, join.start()).strip();
                String after = clause.substring(join.end()).strip();
                if ((PROJECT.matcher(before).find() || INTERNAL.matcher(before).find())
                        && EXTERNAL.matcher(after).find() && !PROJECT.matcher(after).find()
                        && !INTERNAL.matcher(after).find()) {
                    clauses.add(before);
                    clauses.add(after);
                    separated = true;
                    break;
                }
            }
            if (!separated) clauses.add(clause);
        }
        return clauses;
    }

    public boolean permits(String name) {
        if ("attachment_search".equals(name)) return projectFile || roomFile;
        if (SOURCE_TOOLS.contains(name)) return sourceAnalysis;
        if (LOCAL_READ.contains(name)) return localRead;
        if (LOCAL_WRITE.contains(name)) return localWrite;
        if ("web_search".equals(name)) return !externalClauses.isEmpty();
        if ("calculator".equals(name)) return calculator;
        if ("current_time".equals(name)) return time;
        if ("create_excel".equals(name)) return excel;
        if (name != null && (name.startsWith("video_") || "drama_summary_generate".equals(name))) return video;
        return false;
    }

    public boolean memoryLookup() { return memoryLookup; }
    public boolean projectRecall(String projectId) {
        return memoryLookup && !question.matches("(?is).*(개인\\s*선호|내\\s*선호|내 취향|내가 좋아하는|내가 싫어하는|my preference|my favorite).*")
                && (projectId != null || PROJECT.matcher(question).find()
                    || question.matches("(?is).*(운영\\s*서버|내부\\s*서버|배포\\s*일정|개발\\s*(?:규칙|항목|계획)|브랜치\\s*명|deployment schedule|internal server).*"));
    }
    public boolean memoryOnly() {
        return memoryLookup && !projectFile && !roomFile && !localRead && !video && !calculator && !time && !excel && externalClauses.isEmpty();
    }
    public boolean projectFile() { return projectFile; }
    public boolean roomFile() { return roomFile; }
    public boolean sourceAnalysis() { return sourceAnalysis; }
    public boolean localRead() { return localRead; }
    public boolean localWrite() { return localWrite; }
    public boolean webAllowed() { return !externalClauses.isEmpty(); }
    public boolean videoRequested() { return video; }
    public String webQuery() { return String.join(" ", externalClauses); }
    public String memoryQuery() { return memoryOnly() || memoryClauses.isEmpty() ? question : String.join(" ", memoryClauses); }
    public Map<String, Object> constrainedArguments(String name, Map<String, Object> arguments) {
        Map<String, Object> safe = new LinkedHashMap<>(arguments == null ? Map.of() : arguments);
        // Search providers receive only the authorized public clause, not model-derived memory or file content.
        if ("web_search".equals(name) && webAllowed()) safe.put("query", webQuery());
        if ("attachment_search".equals(name)) safe.put("scope", resolveSearchScope(Objects.toString(safe.get("scope"), "ALL")));
        return Map.copyOf(safe);
    }
    public String question() { return question; }

    public String resolveSearchScope(String requested) {
        if ((projectFile && !roomFile) || roomSearchBlocked) return "PROJECT";
        if ((roomFile && !projectFile) || projectSearchBlocked) return "ROOM";
        if ("PROJECT".equalsIgnoreCase(requested)) return "PROJECT";
        if ("ROOM".equalsIgnoreCase(requested)) return "ROOM";
        return "ALL";
    }

    public static String safeToolName(String name) {
        return name != null && (LOCAL_READ.contains(name) || LOCAL_WRITE.contains(name) || SOURCE_TOOLS.contains(name)
                || Set.of("attachment_search", "web_search", "current_time", "calculator", "create_excel", "video_shorts_generate",
                    "video_summary_generate", "drama_summary_generate", "video_edit", "video_font_list", "video_style_preset_lookup",
                    "project_memory_save").contains(name)) ? name : "UNKNOWN";
    }

    public void blockSearchScope(String scope) {
        if ("PROJECT".equals(scope) || "ALL".equals(scope)) projectSearchBlocked = true;
        if ("ROOM".equals(scope) || "ALL".equals(scope)) roomSearchBlocked = true;
    }
    public boolean searchAllowed(String scope) {
        return !("PROJECT".equals(scope) && projectSearchBlocked || "ROOM".equals(scope) && roomSearchBlocked
                || "ALL".equals(scope) && (projectSearchBlocked || roomSearchBlocked));
    }

    public void setAllowed(Collection<String> names) { allowed = Set.copyOf(names); }
    public boolean allowsExecution(String name) { return allowed.contains(name); }
    public Set<String> allowed() { return allowed; }
    public void modelCalled() { modelCalls.incrementAndGet(); }
    public void toolCalled(String name, Map<String, Object> arguments) {
        toolCalls.incrementAndGet();
        if ("attachment_search".equals(name) && projectFile
                && !"ROOM".equals(resolveSearchScope(Objects.toString(arguments.get("scope"), "ALL")))) {
            projectSearchAttempted.set(true);
        }
    }

    public String classification() {
        List<String> labels = new ArrayList<>();
        if (memoryLookup) labels.add("MEMORY");
        if (projectFile) labels.add("PROJECT_FILES");
        if (roomFile) labels.add("ROOM_FILES");
        if (sourceAnalysis) labels.add("SOURCE");
        if (localRead) labels.add(localWrite ? "LOCAL_EDIT" : "LOCAL_READ");
        if (webAllowed()) labels.add("WEB");
        if (video) labels.add("VIDEO");
        if (calculator) labels.add("CALCULATOR");
        if (time) labels.add("TIME");
        if (excel) labels.add("EXCEL");
        return labels.isEmpty() ? "CHAT" : String.join("+", labels);
    }

    public void logCompletion(ChatRequest request, long requestStarted) {
        if (!logged.compareAndSet(false, true)) return;
        log.info("Context routing completed. roomId={}, projectId={}, intent={}, allowedTools={}, projectMemorySelected={}, projectFileRequested={}, projectSearchAttempted={}, projectFileUsed={}, webAllowed={}, localAllowed={}, modelCalls={}, toolCalls={}, durationMs={}",
                request.getRoomId(), request.getRagProjectId(), classification(), allowed,
                request.getSelectedProjectMemories().size(), projectFile, projectSearchAttempted.get(), request.usedProjectRag(), webAllowed(), localRead,
                modelCalls.get(), toolCalls.get(), (System.nanoTime() - requestStarted) / 1_000_000);
    }
}
