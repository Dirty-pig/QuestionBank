package com.extr.controller;

import java.io.FileNotFoundException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;

import com.extr.controller.domain.AnswerSheetItem;
import com.extr.controller.domain.ExamFinishParam;
import com.extr.controller.domain.Message;
import com.extr.controller.domain.PaperCreatorParam;
import com.extr.controller.domain.QuestionClassificationParam;
import com.extr.controller.domain.QuestionFilter;
import com.extr.controller.domain.QuestionImproveResult;
import com.extr.controller.domain.QuestionQueryResult;
import com.extr.domain.exam.ExamHistory;
import com.extr.domain.exam.ExamPaper;
import com.extr.domain.question.AnswerStage;
import com.extr.domain.question.Comment;
import com.extr.domain.question.Comments;
import com.extr.domain.question.Field;
import com.extr.domain.question.KnowledgePoint;
import com.extr.domain.question.Question;
import com.extr.domain.question.QuestionContent;
import com.extr.domain.question.QuestionAnswerStage;
import com.extr.domain.question.QuestionHistory;
import com.extr.domain.question.QuestionType;
import com.extr.domain.question.UserQuestionHistory;
import com.extr.domain.user.User;
import com.extr.file.util.FileUploadUtil;
import com.extr.security.UserInfo;
import com.extr.service.ExamService;
import com.extr.service.CommentService;
import com.extr.service.QuestionService;
import com.extr.service.QuestionDuplicateCheck;
import com.extr.service.UserService;
import com.extr.util.Page;
import com.extr.util.QuestionAdapter;
import com.extr.util.StandardPasswordEncoderForSha1;
import com.extr.util.TextLengthValidator;
import com.extr.util.xml.Object2Xml;

@Controller
@RequestMapping("/api/app")
public class AppApiController {

    @Autowired
    private com.extr.service.MemberExamService memberExamService;

    @Autowired
    private com.extr.service.DepartmentService departments;

    @Value("${examxx.admin-registration-code-sha256:}")
    private String adminRegistrationCodeHash;

    @RequestMapping(value = "/auth/options", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> registrationOptions() {
        return Map.of("departments", departments.options());
    }

    @Autowired
    private BaseController baseController;
    @Autowired private com.extr.service.CategoryAccessService categoryAccess;
    @Autowired private com.extr.service.MemberRoleService memberRoles;
    @Autowired private com.extr.persistence.QuestionMapper questionMapper;
    @Autowired
    private com.extr.service.DashboardService dashboardService;
    @Autowired
    private com.extr.service.WrongQuestionService wrongQuestionService;
    @Autowired
    private ExamService examService;
    @Autowired
    private CommentService commentService;
    @Autowired
    private QuestionService questionService;
    @Autowired
    private com.extr.service.QuestionCatalogService questionCatalog;
    @Autowired
    private UserService userService;

    @Autowired
    private com.extr.persistence.UserMapper accountUsers;
    @Autowired
    private AuthenticationManager authenticationManager;

    @Autowired
    private com.extr.security.AccountSessions accountSessions;

    @Autowired
    private com.extr.service.ExamSessionGuard examSessionGuard;

    @Autowired
    private com.extr.security.UserAccessPolicy userAccessPolicy;

    @RequestMapping(value = "/auth/me", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> me(HttpServletRequest request) {
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        UserInfo userInfo = getCurrentUser();
        payload.put("authenticated", Boolean.valueOf(userInfo != null));
        payload.put("user", buildUserPayload(userInfo));
        if (userInfo != null) {
            Integer activePaper = examSessionGuard.activePaper(request.getSession(false), userInfo.getUserid());
            if (activePaper != null) payload.put("activeExamPaperId", activePaper);
        }
        return payload;
    }

    @RequestMapping(value = "/auth/login", method = RequestMethod.POST)
    public @ResponseBody Map<String, Object> login(
            @org.springframework.web.bind.annotation.RequestBody User user,
            HttpServletRequest request, HttpServletResponse response) {
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        String username = user == null || user.getUsername() == null ? ""
                : user.getUsername().trim();
        String password = user == null || user.getPassword() == null ? ""
                : user.getPassword();
        if (username.isBlank()
                || !TextLengthValidator.isRequiredTextValid(password)) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            payload.put("result", "failed");
            payload.put("messageInfo", "用户名或密码不能为空");
            return payload;
        }

        try {
            Authentication authentication = authenticationManager
                    .authenticate(new UsernamePasswordAuthenticationToken(
                            username, password));
            accountSessions.establish(authentication, request, response);
            examSessionGuard.clear(request.getSession(false));
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            HttpSession session = request.getSession(true);
            session.setAttribute(
                    HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                    context);

            UserInfo userInfo = resolveUserInfo(authentication);
            syncLoginTimes(userInfo);

            payload.put("result", "success");
            payload.put("targetUrl", "/home");
            payload.put("authenticated", Boolean.TRUE);
            payload.put("user", buildUserPayload(userInfo));
            return payload;
        } catch (AuthenticationServiceException e) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            payload.put("result", "failed");
            payload.put("messageInfo", e.getMessage());
            return payload;
        } catch (AuthenticationException e) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            payload.put("result", "failed");
            payload.put("messageInfo", "用户名或密码错误");
            return payload;
        }
    }

    @RequestMapping(value = "/auth/logout", method = RequestMethod.POST)
    public @ResponseBody Map<String, Object> logout(HttpServletRequest request,
            HttpServletResponse response) {
        Authentication authentication = SecurityContextHolder.getContext()
                .getAuthentication();
        new SecurityContextLogoutHandler().logout(request, response,
                authentication);
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("result", "success");
        payload.put("authenticated", Boolean.FALSE);
        payload.put("user", null);
        return payload;
    }

    public record RegistrationRequest(String email, String password, String department, String truename,
            String accountType, String registrationCode) {}

    @RequestMapping(value = "/auth/register", method = RequestMethod.POST)
    public @ResponseBody Message register(
            @RequestBody RegistrationRequest request, HttpServletResponse response) {
        Message message = new Message();
        String accountType = request.accountType() == null ? "member" : request.accountType();
        if (!"member".equals(accountType) && !"admin".equals(accountType)) {
            response.setStatus(400);
            message.setResult("error");
            message.setMessageInfo("请选择普通成员或管理员注册");
            return message;
        }
        boolean administrator = "admin".equals(accountType);
        if (administrator) {
            if (!adminRegistrationCodeHash.matches("[a-fA-F0-9]{64}")) {
                response.setStatus(503);
                message.setResult("error");
                message.setMessageInfo("管理员注册暂未开放，请联系管理员");
                return message;
            }
            if (!matchesAdminRegistrationCode(request.registrationCode())) {
                response.setStatus(400);
                message.setResult("error");
                message.setMessageInfo("管理员注册码无效，请核对后重试");
                return message;
            }
        }
        User input = new User();
        input.setEmail(request.email());
        input.setTruename(request.truename());
        input.setPassword(request.password());
        input.setDepartment(request.department());
        return createNamedAccount(input, administrator, "0", response);
    }

    private Message createNamedAccount(User input, boolean administrator, String creator,
            HttpServletResponse response) {
        Message message = new Message();
        String emailInput = input.getEmail();
        String nameInput = input.getTruename();
        String rawPassword = input.getPassword();
        String email = emailInput == null ? "" : emailInput.trim().toLowerCase(Locale.ROOT);
        if (!TextLengthValidator.isRequiredTextValid(email)
                || !email.matches("[a-z0-9._%+\\-]+@seavo\\.com")) {
            response.setStatus(400);
            message.setResult("error");
            message.setMessageInfo("请使用有效的 @seavo.com 公司邮箱（不超过40个字符）");
            return message;
        }
        if (!TextLengthValidator.isRequiredTextValid(rawPassword) || rawPassword.length() > 40) {
            response.setStatus(400);
            message.setResult("error");
            message.setMessageInfo("密码须为1至40个字符，且不能全为空格");
            return message;
        }
        String name = nameInput == null ? "" : nameInput.strip();
        if (name.isBlank() || !validAccountName(name)) {
            response.setStatus(400);
            message.setResult("error");
            message.setMessageInfo("请填写姓名，邮箱请填在公司邮箱栏");
            return message;
        }
        if (!accountUsers.getUserIdsByEmail(email).isEmpty()) {
            response.setStatus(409);
            message.setResult("duplicate-username");
            message.setMessageInfo("该邮箱已有账号，请直接登录");
            return message;
        }
        User user = new User();
        user.setUsername(email);
        user.setEmail(email);
        user.setTruename(name);
        user.setPassword(rawPassword);
        user.setDepartment(input.getDepartment());
        user.setPhone(input.getPhone());
        user.setCreator(creator);
        user.setCreate_date(new Date());
        user.setFieldId(0);
        if (!validateUserText(user, message)) {
            response.setStatus(400);
            return message;
        }
        String password = user.getPassword() + "{" + user.getUsername() + "}";
        String resultPassword = new StandardPasswordEncoderForSha1()
                .encode(password);
        user.setPassword(resultPassword);
        user.setEnabled("1");
        try {
            if (administrator) {
                userService.addAdmin(user);
            } else {
                userService.addUser(user);
            }
        } catch (org.springframework.web.server.ResponseStatusException error) {
            throw error;
        } catch (Exception e) {
            if ("duplicate-username".equals(e.getMessage())) {
                response.setStatus(409);
                message.setResult(e.getMessage());
                message.setMessageInfo("该邮箱已有账号，请直接登录");
            } else {
                response.setStatus(500);
                message.setResult("error");
                message.setMessageInfo("账号创建失败，请稍后重试");
            }
        }
        return message;
    }

    private boolean matchesAdminRegistrationCode(String code) {
        if (code == null || code.length() > 128) return false;
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(code.getBytes(StandardCharsets.UTF_8));
            byte[] expected = java.util.HexFormat.of().parseHex(adminRegistrationCodeHash);
            return java.security.MessageDigest.isEqual(expected, digest);
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @RequestMapping(value = "/home", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> home() {
        ExtendedModelMap model = new ExtendedModelMap();
        baseController.appendBaseInfo(model);
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.putAll(model);
        UserInfo user = getCurrentUser();
        payload.put("user", buildUserPayload(user));
        @SuppressWarnings("unchecked")
        List<KnowledgePoint> points = (List<KnowledgePoint>) model.get("knowledgelist");
        payload.putAll(dashboardService.build(user, points));
        for (String key : List.of("historypaper", "practicepaper", "expertpaper")) {
            Object value = payload.get(key);
            if (value instanceof List<?> list) for (Object item : list)
                if (item instanceof ExamPaper paper) { paper.setContent(null); paper.setAnswer_sheet(null); }
        }
        return payload;
    }

    @RequestMapping(value = "/student/user-center", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> userCenter(@RequestParam(defaultValue = "false") boolean frequency) {
        UserInfo userInfo = getCurrentUser();
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("username", userInfo == null ? null : userInfo.getUsername());
        User profile = userInfo == null ? null : userService.getUserById(userInfo.getUserid());
        payload.put("trueName", profile == null ? null : profile.getTruename());
        payload.put("email", userInfo == null ? null : userInfo.getEmail());
        payload.put("field", userInfo == null ? null : categoryAccess.access(userInfo.getUserid()).label());
        payload.put("categoryAccess", userInfo == null ? null : categoryAccess.access(userInfo.getUserid()));
        payload.put("lastLoginTime", userInfo == null ? null : userInfo.getLastLoginTime());
        if (frequency) {
            var history = questionService.getUserQuestionHistoryByUserId(userInfo.getUserid());
            payload.put("practice", com.extr.service.PracticeFrequency.summarize(history,
                    categoryAccess.points(userInfo), questionService.getAnswerStageList(null),
                    categoryAccess.practiceMemberships(userInfo)));
            return payload;
        }
        List<Map<String, Object>> statistics = buildStatisticsResultList(userInfo);
        payload.put("statistics", statistics);
        payload.put("labels", buildLabels(statistics));
        payload.put("finishrate", buildFinishData(statistics));
        payload.put("correctrate", buildCorrectData(statistics));
        payload.put("answerStageAnalysisList", buildAnswerStageAnalysisList(userInfo));
        return payload;
    }

    @RequestMapping(value = "/student/analysis", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> analysis() {
        UserInfo userInfo = getCurrentUser();
        List<Map<String, Object>> statistics = buildStatisticsResultList(userInfo);
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("lastLoginTime", userInfo == null ? null : userInfo.getLastLoginTime());
        payload.put("kparl", statistics);
        payload.put("labels", buildLabels(statistics));
        payload.put("finishrate", buildFinishData(statistics));
        payload.put("correctrate", buildCorrectData(statistics));
        payload.put("answerStageAnalysisList", buildAnswerStageAnalysisList(userInfo));
        return payload;
    }

    @RequestMapping(value = "/student/setting", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> setting() {
        UserInfo userInfo = getCurrentUser();
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        User profile=userInfo==null?null:userService.getUserById(userInfo.getUserid());
        if(profile!=null){profile.setPassword(null);profile.setFieldName(categoryAccess.access(userInfo.getUserid()).label());}
        payload.put("user",profile);
        return payload;
    }

    public record ProfileUpdate(String email, String phone, String truename, String department) {}

    @RequestMapping(value = "/student/setting", method = RequestMethod.POST)
    public @ResponseBody Message updateSetting(
            @RequestBody ProfileUpdate request) {
        User user = new User();
        user.setEmail(request.email());
        user.setPhone(request.phone());
        user.setTruename(request.truename());
        user.setDepartment(request.department());
        Message message = new Message();
        UserInfo userInfo = getCurrentUser();
        if (userInfo == null) {
            message.setResult("error");
            message.setMessageInfo("未登录");
            return message;
        }
        if (!validateOptionalUserText(user, message)) {
            return message;
        }
        try {
            user.setId(userInfo.getUserid());
            user.setUsername(userInfo.getUsername());
            user.setFieldId(0);
            userService.updateUser(user, null);
        } catch (org.springframework.web.server.ResponseStatusException error) {
            throw error;
        } catch (Exception e) {
            message.setResult(e.getClass().getName());
        }
        return message;
    }

    @RequestMapping(value = "/student/change-password", method = RequestMethod.POST)
    public @ResponseBody Message changePassword(
            @org.springframework.web.bind.annotation.RequestBody User user) {
        Message message = new Message();
        UserInfo userInfo = getCurrentUser();
        if (userInfo == null) {
            message.setResult("error");
            message.setMessageInfo("未登录");
            return message;
        }
        if (!TextLengthValidator.isRequiredTextValid(user.getPassword())) {
            message.setResult("error");
            message.setMessageInfo(TextLengthValidator.message("密码"));
            return message;
        }
        try {
            String password = user.getPassword() + "{" + userInfo.getUsername() + "}";
            String resultPassword = new StandardPasswordEncoderForSha1().encode(password);
            User update = new User();
            update.setId(userInfo.getUserid());
            update.setUsername(userInfo.getUsername());
            update.setPassword(resultPassword);
            userService.updateUser(update, null);
        } catch (Exception e) {
            message.setResult(e.getClass().getName());
        }
        return message;
    }

    @RequestMapping(value = "/student/exam-history", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> examHistory(
            @RequestParam(value = "page", required = false, defaultValue = "1") int page) {
        UserInfo userInfo = getCurrentUser();
        Page<ExamHistory> pageModel = new Page<ExamHistory>();
        pageModel.setPageNo(page);
        pageModel.setPageSize(20);
        List<ExamHistory> historyList = examService.getUserExamHistoryListByUserId(
                userInfo.getUserid(), pageModel);
        var displays = examScores.historyDisplays(historyList);
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (ExamHistory history : historyList) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("histId", Integer.valueOf(history.getHistId()));
            item.put("examPaperId", Integer.valueOf(history.getExamPaperId()));
            item.put("paperName", history.getPaperName());
            item.put("duration", Integer.valueOf(history.getDuration()));
            item.put("pointGet", Float.valueOf(history.getPointGet()));
            var display = displays.get(history.getHistId());
            if (display != null) {
                item.put("pointGet", history.getSubmitTime() == null ? null : display.finalScore(history.getPointGet()));
                item.put("scaledScore", true);
            }
            item.put("createTime", formatDate(history.getCreateTime()));
            item.put("submitTime", formatDate(history.getSubmitTime()));
            items.add(item);
        }
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("items", items);
        payload.put("page", buildPagePayload(pageModel));
        return payload;
    }

    @Autowired private com.extr.service.PersonalExamHistoryService personalExams;

    @GetMapping("/admin/users/{userId}/exam-history/reports")
    public @ResponseBody Map<String,Object> managedExamHistory(@PathVariable int userId,
            @RequestParam(defaultValue = "1") int page) {
        userAccessPolicy.requireOrdinaryMember(userId);
        User member = userService.getUserById(userId);
        if (member == null) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "成员不存在");
        String name = member.getTruename();
        return Map.of("memberName",name == null || name.isBlank() ? member.getUsername() : name,
                "history",personalExams.history(userId,page));
    }

    @GetMapping("/admin/users/{userId}/exam-history/reports/{historyId}")
    public @ResponseBody com.extr.service.PersonalExamHistoryService.Report managedExamDetails(
            @PathVariable int userId,@PathVariable int historyId) {
        userAccessPolicy.requireOrdinaryMember(userId);
        return personalExams.report(userId,historyId);
    }

    @GetMapping("/admin/users/{userId}/exam-history/trends")
    public @ResponseBody com.extr.service.PersonalExamHistoryService.Trends managedExamTrends(
            @PathVariable int userId,@RequestParam String paperType) {
        userAccessPolicy.requireOrdinaryMember(userId);
        return personalExams.trends(userId,paperType);
    }

    @GetMapping("/student/exam-history/reports")
    public @ResponseBody com.extr.service.PersonalExamHistoryService.HistoryPage personalExamHistory(
            @RequestParam(defaultValue = "1") int page) {
        return personalExams.history(getCurrentUser().getUserid(), page);
    }

    @GetMapping("/student/exam-history/reports/{historyId}")
    public @ResponseBody com.extr.service.PersonalExamHistoryService.Report personalExamDetails(@PathVariable int historyId) {
        return personalExams.report(getCurrentUser().getUserid(), historyId);
    }

    @GetMapping("/student/exam-history/trends")
    public @ResponseBody com.extr.service.PersonalExamHistoryService.Trends personalExamTrends(@RequestParam String paperType) {
        return personalExams.trends(getCurrentUser().getUserid(), paperType);
    }

    @RequestMapping(value = "/student/practice/improve/{knowledgePointId}/{questionTypeId}", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> practiceImprove(
            @PathVariable("knowledgePointId") int knowledgePointId,
            @PathVariable("questionTypeId") int questionTypeId,
            HttpServletRequest request) {
        return practiceByPoint(knowledgePointId, questionTypeId, request);
    }

    @RequestMapping(value = "/student/practice/improve-answer-stage/{answerStageId}/{questionTypeId}", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> practiceImproveByAnswerStage(
            @PathVariable("answerStageId") int answerStageId,
            @PathVariable("questionTypeId") int questionTypeId,
            HttpServletRequest request) {
        return practiceByStage(answerStageId, questionTypeId, request);
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> boundedQuestionError(org.springframework.web.server.ResponseStatusException error) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(error.getStatusCode());
        if (error.getStatusCode().value() == 429) response.header("Retry-After", "10");
        return response.body(Map.of("result", "error", "messageInfo", error.getReason() == null ? "请求参数无效" : error.getReason()));
    }

    @RequestMapping(value = "/student/wrong-questions", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> wrongQuestions(
            @RequestParam(defaultValue = "0") int after, @RequestParam(defaultValue = "0") int pointId,
            @RequestParam(defaultValue = "0") int typeId, @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String pointName, HttpServletRequest request) {
        try (var guard = wrongQuestionService.acquire(request.getSession())) {
            var batch = wrongQuestionService.page(getCurrentUser(), after, pointId, typeId, limit, true, false, null, pointName);
            return Map.of("items", batch.items(), "nextCursor", batch.nextCursor(), "hasMore", batch.hasMore(),
                    "pageSize", batch.pageSize(), "points", batch.points().stream()
                    .map(p -> Map.of("id", p.getPointId(), "name", p.getPointName())).toList());
        }
    }

    @RequestMapping(value = "/student/practice-categories", method = RequestMethod.GET)
    public @ResponseBody List<QuestionImproveResult> practiceCategories() {
        return practiceCategoryCounts(0, 0);
    }

    @RequestMapping(value = "/student/practice-catalog", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> practiceCatalog(
            @RequestParam(defaultValue = "0") int fieldId, @RequestParam(defaultValue = "0") int stageId,
            HttpServletRequest request) {
        try (var guard = wrongQuestionService.acquire(request.getSession())) {
            if (stageId < 0)
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "入职阶段参数无效");
            var items = practiceCategoryCounts(fieldId, stageId);
            var stages = questionService.getAnswerStageList(null).stream()
                    .filter(stage -> stage.getState() == 1)
                    .map(stage -> Map.of("stageId", stage.getStageId(), "stageName", stage.getStageName()))
                    .toList();
            return Map.of("banks", categoryAccess.access(getCurrentUser().getUserid()).fields(),
                    "stages", stages, "items", items);
        }
    }

    private List<QuestionImproveResult> practiceCategoryCounts(int fieldId, int stageId) {
        return wrongQuestionService.countByPointName(
                        wrongQuestionService.allowedPoints(getCurrentUser(), fieldId), stageId).stream()
                .filter(item -> item.getQuestionTypeId() == 1 || item.getQuestionTypeId() == 2
                        || item.getQuestionTypeId() == 4 || item.getQuestionTypeId() == 5)
                .toList();
    }

    @RequestMapping(value = "/student/question-training", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> questionTraining(
            @RequestParam(defaultValue = "wrong") String source,
            @RequestParam(defaultValue = "0") int after, @RequestParam(defaultValue = "0") int pointId,
            @RequestParam(defaultValue = "0") int typeId, @RequestParam(defaultValue = "5") int limit,
            @RequestParam(required = false) String ids, @RequestParam(required = false) String pointName,
            @RequestParam(defaultValue = "false") boolean skipPracticed,
            @RequestParam(defaultValue = "0") int fieldId, @RequestParam(defaultValue = "0") int stageId,
            HttpServletRequest request) {
        try (var guard = wrongQuestionService.acquire(request.getSession())) {
            return boundedTrainingPayload(source, after, pointId, typeId, limit, ids, request, false,
                    pointName, skipPracticed, fieldId, stageId);
        }
    }

    @RequestMapping(value = "/student/wrong-questions/{questionId}", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> wrongQuestionDetail(@PathVariable int questionId, HttpServletRequest request) {
        try (var guard = wrongQuestionService.acquire(request.getSession())) {
            return boundedTrainingPayload("wrong", 0, 0, 0, 1, String.valueOf(questionId), request, true);
        }
    }

    private Map<String, Object> boundedTrainingPayload(String source, int after, int pointId, int typeId,
            int limit, String ids, HttpServletRequest request, boolean detail) {
        return boundedTrainingPayload(source, after, pointId, typeId, limit, ids, request, detail, null, false, 0, 0);
    }

    private Map<String, Object> boundedTrainingPayload(String source, int after, int pointId, int typeId,
            int limit, String ids, HttpServletRequest request, boolean detail, String pointName, boolean skipPracticed,
            int fieldId, int stageId) {
        if (!"wrong".equals(source) && !"practice".equals(source))
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "训练来源无效");
        List<Integer> selected = wrongQuestionService.parseSelected(ids);
        boolean filterPracticed = skipPracticed && selected == null && "practice".equals(source);
        int userId = getCurrentUser().getUserid();
        UserQuestionHistory previous = filterPracticed ? questionService.getUserQuestionHistoryByUserId(userId) : null;
        var batch = wrongQuestionService.page(getCurrentUser(), after, pointId, typeId, limit,
                "wrong".equals(source), true, selected, pointName, previous, fieldId, stageId);
        List<QuestionQueryResult> questions = wrongQuestionService.hydrate(batch.items());
        if (selected != null && questions.isEmpty())
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "题目已不在当前训练范围，请刷新清单");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("practiceName", "wrong".equals(source) ? "错题训练" : "分类练习");
        result.put("fieldName", pointName == null ? resolveFieldName(questions) : pointName);
        result.put("questionTypeName", typeId == 0 ? "全部题型" : resolveQuestionTypeName(typeId));
        result.put("questionTypeId", typeId);
        result.put("amount", questions.size());
        result.put("finishedQuestionIds", List.of());
        result.put("nextCursor", batch.nextCursor());
        result.put("hasMore", selected == null && batch.hasMore());
        result.put("pageSize", batch.pageSize());
        result.put("items", renderPracticeItems(questions, buildBaseUrl(request)));
        if (!filterPracticed) previous = questionService.getUserQuestionHistoryByUserId(userId);
        Map<Integer, Object> feedback = new LinkedHashMap<>();
        for (QuestionQueryResult question : questions) {
            QuestionHistory submitted = findTrainingHistory(previous, question.getQuestionId());
            if (submitted != null && submitted.getQuestionTypeId() == question.getQuestionTypeId()) {
                boolean inWrong = previous.getHistory().getOrDefault(0, Collections.emptyMap()).containsKey(question.getQuestionId());
                feedback.put(question.getQuestionId(), trainingFeedback(question, submitted, inWrong));
            }
        }
        if (!detail && !questions.isEmpty()) {
            synchronized (request.getSession()) {
                var batches = trainingBatches(request.getSession());
                batches.values().removeIf(value -> System.currentTimeMillis() - value.created > 1800000);
                while (batches.size() >= 8) batches.remove(batches.keySet().iterator().next());
                String batchId = java.util.UUID.randomUUID().toString();
                batches.put(batchId, new TrainingBatch(getCurrentUser().getUserid(), source,
                        questions.stream().map(QuestionQueryResult::getQuestionId).toList()));
                result.put("batchId", batchId);
            }
        }
        result.put("results", feedback);
        result.put("finishedQuestionIds", new ArrayList<>(feedback.keySet()));
        return result;
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor=Exception.class)
    @RequestMapping(value = "/student/question-training/submit", method = RequestMethod.POST)
    public @ResponseBody Map<String, Object> submitQuestionTraining(
            @RequestParam(defaultValue = "wrong") String source,
            @RequestBody QuestionHistory answer, HttpServletRequest request) throws Exception {
        categoryAccess.lockUser(getCurrentUser().getUserid());
        synchronized (request.getSession()) {
        try (var guard = wrongQuestionService.acquire(request.getSession())) {
            if (!"wrong".equals(source) && !"practice".equals(source))
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "训练来源无效");
            if (answer.getMyAnswer() == null || answer.getMyAnswer().isBlank() || answer.getMyAnswer().length() > 4096)
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "答案不能为空且不能超过4096个字符");
            var batch = wrongQuestionService.page(getCurrentUser(), 0, 0, 0, 1, "wrong".equals(source), true, List.of(answer.getQuestionId()));
            var questions = wrongQuestionService.hydrate(batch.items());
            if (questions.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "题目已不在当前训练范围，请刷新清单");
            var question = questions.get(0);
            answer.setQuestionTypeId(question.getQuestionTypeId());
            answer.setPointId(question.getKnowledgePointId());
            answer.setAnswer(question.getAnswer());
            answer.setFrom(1);
            answer.setExamPaperId(0);
            answer.setGradingStatus(null); // Submission cannot forge a self-assessment.
            var stored = updatePracticeHistory(answer);
            return trainingFeedback(question, answer, stored.bucket() == 0);
        }
        }
    }

    private static class TrainingBatch {
        final int owner;
        final String source;
        final List<Integer> ids;
        final long created = System.currentTimeMillis();
        Map<Integer, String> answers;
        Map<String, Object> response;
        TrainingBatch(int owner, String source, List<Integer> ids) {
            this.owner = owner; this.source = source; this.ids = ids;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, TrainingBatch> trainingBatches(HttpSession session) {
        var batches = (Map<String, TrainingBatch>) session.getAttribute("trainingBatches");
        if (batches == null) {
            batches = new LinkedHashMap<>(); session.setAttribute("trainingBatches", batches);
        }
        return batches;
    }

    public record TrainingBatchAnswer(int questionId, String myAnswer) { }
    public record TrainingBatchSubmission(String batchId, List<TrainingBatchAnswer> answers) { }

    @org.springframework.transaction.annotation.Transactional(rollbackFor=Exception.class)
    @RequestMapping(value = "/student/question-training/batch-submit", method = RequestMethod.POST)
    public @ResponseBody Map<String, Object> submitTrainingBatch(
            @RequestBody TrainingBatchSubmission submission, HttpServletRequest request) throws Exception {
        categoryAccess.lockUser(getCurrentUser().getUserid());
        synchronized (request.getSession()) {
        try (var guard = wrongQuestionService.acquire(request.getSession())) {
            var batch = trainingBatches(request.getSession()).get(submission.batchId());
            if (batch == null || batch.owner != getCurrentUser().getUserid() || System.currentTimeMillis() - batch.created > 1800000)
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT, "本批训练已过期，请重新加载后作答");
            if (submission.answers() == null || submission.answers().isEmpty() || submission.answers().size() > 5)
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "每批需提交1至5题");
            Map<Integer, String> answers = new LinkedHashMap<>();
            for (var answer : submission.answers()) {
                if (answer == null || answer.myAnswer() == null || answer.myAnswer().isBlank() || answer.myAnswer().length() > 4096
                        || answers.putIfAbsent(answer.questionId(), answer.myAnswer().trim()) != null)
                    throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "请完成本批全部题目，答案不能重复或超过4096个字符");
            }
            if (!answers.keySet().equals(new java.util.HashSet<>(batch.ids)))
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "请一次提交本批全部题目");
            categoryAccess.requireQuestions(getCurrentUser(), batch.ids);
            if (batch.response != null) {
                if (!answers.equals(batch.answers))
                    throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT, "本批已经提交，请重新练习后再修改答案");
                return batch.response;
            }
            var available = wrongQuestionService.page(getCurrentUser(), 0, 0, 0, 5, "wrong".equals(batch.source), true, batch.ids);
            var questions = wrongQuestionService.hydrate(available.items());
            if (questions.size() != batch.ids.size())
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT, "本批题目范围已变化，请重新加载后作答");
            List<QuestionHistory> histories = new ArrayList<>();
            for (var question : questions) {
                var answer = new QuestionHistory();
                answer.setQuestionId(question.getQuestionId()); answer.setMyAnswer(answers.get(question.getQuestionId()));
                answer.setQuestionTypeId(question.getQuestionTypeId()); answer.setPointId(question.getKnowledgePointId());
                answer.setAnswer(question.getAnswer()); answer.setFrom(1); answer.setExamPaperId(0);
                histories.add(answer);
            }
            var stored = updatePracticeHistories(histories);
            Map<Integer, Object> results = new LinkedHashMap<>();
            for (int index = 0; index < questions.size(); index++)
                results.put(questions.get(index).getQuestionId(), trainingFeedback(questions.get(index), histories.get(index), stored.get(index).bucket() == 0));
            batch.answers = answers;
            batch.response = Map.of("result", "success", "submittedCount", questions.size(), "results", results);
            return batch.response;
        }
        }
    }

    public record TrainingReview(int questionId, Boolean isRight) { }

    @org.springframework.transaction.annotation.Transactional(rollbackFor=Exception.class)
    @RequestMapping(value = "/student/question-training/review", method = RequestMethod.POST)
    public @ResponseBody Map<String, Object> reviewQuestionTraining(
            @RequestBody TrainingReview review, HttpServletRequest request) throws Exception {
        categoryAccess.lockUser(getCurrentUser().getUserid());
        synchronized (request.getSession()) {
        try (var guard = wrongQuestionService.acquire(request.getSession())) {
            if (review.isRight() == null)
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择自评结果");
            var batch = wrongQuestionService.page(getCurrentUser(), 0, 0, 0, 1, false, true, List.of(review.questionId()));
            var questions = wrongQuestionService.hydrate(batch.items());
            QuestionHistory submitted = findTrainingHistory(questionService.getUserQuestionHistoryByUserId(getCurrentUser().getUserid()), review.questionId());
            if (questions.isEmpty() || submitted == null)
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "没有可自评的本人作答记录，请先提交本题");
            var question = questions.get(0);
            if (question.getQuestionTypeId() < 5 || submitted.getQuestionTypeId() != question.getQuestionTypeId())
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "该题不支持主观题自评");
            submitted.setAnswer(question.getAnswer());
            submitted.setPointId(question.getKnowledgePointId());
            submitted.setRight(review.isRight());
            submitted.setGradingStatus("self_marked");
            var stored = updatePracticeHistory(submitted);
            return trainingFeedback(question, submitted, stored.bucket() == 0);
        }
        }
    }

    private QuestionHistory findTrainingHistory(UserQuestionHistory previous, int questionId) {
        if (previous == null || previous.getHistory() == null) return null;
        QuestionHistory latest = null;
        for (var bucket : previous.getHistory().values()) {
            if (bucket == null) continue;
            QuestionHistory item = bucket.get(questionId);
            if (item != null && (latest == null || (item.getTime() != null && (latest.getTime() == null || item.getTime().after(latest.getTime()))))) latest = item;
        }
        return latest;
    }

    private Map<String, Object> trainingFeedback(QuestionQueryResult question, QuestionHistory submitted, boolean inWrong) {
        boolean subjective = question.getQuestionTypeId() >= 5;
        String grading = subjective ? ("self_marked".equals(submitted.getGradingStatus()) ? "self_marked" : "self_review") : "auto";
        Map<String, Object> feedback = new LinkedHashMap<>();
        feedback.put("result", "success"); feedback.put("questionId", question.getQuestionId());
        feedback.put("gradingStatus", grading);
        feedback.put("isRight", "self_review".equals(grading) ? null : submitted.isRight());
        feedback.put("inWrongQuestions", inWrong);
        feedback.put("myAnswer", submitted.getMyAnswer());
        return feedback;
    }

    @RequestMapping(value = "/student/practice/incorrect/{knowledgePointId}", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> practiceIncorrect(@PathVariable int knowledgePointId,
            @RequestParam(defaultValue = "0") int after, HttpServletRequest request) {
        try (var guard = wrongQuestionService.acquire(request.getSession())) {
            return boundedTrainingPayload("wrong", after, knowledgePointId, 0, 5, null, request, false);
        }
    }

    @RequestMapping(value = "/student/practice/improve-his/{knowledgePointId}/{questionTypeId}", method = RequestMethod.GET)
    public @ResponseBody List<Integer> practiceImproveHistory(
            @PathVariable("knowledgePointId") int knowledgePointId,
            @PathVariable("questionTypeId") int questionTypeId) {
        categoryAccess.requirePoint(getCurrentUser(), knowledgePointId);
        return loadFinishedQuestionIds(knowledgePointId, questionTypeId);
    }

    @RequestMapping(value = "/student/exam-papers", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> examPapers(
            @RequestParam(value = "paperType", required = false, defaultValue = "0") int paperType) {
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("paperType", Integer.valueOf(paperType));
        payload.put("items", memberExamService.paperEntries(examService.getExamPaperList4Exam(paperType),
                getCurrentUser().getUserid()));
        return payload;
    }

    @RequestMapping(value = "/admin/questions", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> adminQuestions(
            @RequestParam(value = "fieldId", required = false, defaultValue = "0") int fieldId,
            @RequestParam(value = "knowledge", required = false, defaultValue = "0") int knowledge,
            @RequestParam(value = "questionType", required = false, defaultValue = "0") int questionType,
            @RequestParam(value = "answerStageId", required = false, defaultValue = "0") int answerStageId,
            @RequestParam(value = "categoryL1", required = false, defaultValue = "") String categoryL1,
            @RequestParam(value = "categoryL2", required = false, defaultValue = "") String categoryL2,
            @RequestParam(value = "searchParam", required = false, defaultValue = "0") String searchParam,
            @RequestParam(value = "page", required = false, defaultValue = "1") int page,
            @RequestParam(required = false) List<Integer> excludedIds) {
        QuestionFilter filter = new QuestionFilter();
        if (excludedIds != null && (excludedIds.size() > 1000 || excludedIds.stream().anyMatch(id -> id == null || id <= 0)))
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "排除题目编号无效，每次最多1000题");
        filter.setExcludedIds(excludedIds == null ? List.of() : excludedIds.stream().distinct().toList());
        filter.setFieldId(fieldId);
        filter.setKnowledge(knowledge);
        filter.setQuestionType(questionType);
        filter.setAnswerStageId(answerStageId);
        filter.setCategoryL1(categoryL1);
        filter.setCategoryL2(categoryL2);
        if ("0".equals(searchParam)) {
            searchParam = "-1";
        }
        filter.setSearchParam(searchParam);

        Page<Question> pageModel = new Page<Question>();
        pageModel.setPageNo(page);
        pageModel.setPageSize(20);

        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("filters", filter);
        payload.put("items", questionService.getQuestionList(pageModel, filter));
        payload.put("fieldList", questionService.getAllField(null));
        payload.put("knowledgeList", questionService.getKnowledgePointByFieldId(fieldId, null));
        payload.put("questionTypeList", questionService.getQuestionTypeList());
        payload.put("answerStageList", questionService.getAnswerStageList(null));
        payload.put("page", buildPagePayload(pageModel));
        return payload;
    }

    public record QuestionCandidates(int fieldId, int knowledge, int questionType, int answerStageId,
            String searchParam, int page, List<Integer> excludedIds) { }

    @RequestMapping(value = "/admin/questions/candidates", method = RequestMethod.POST)
    public @ResponseBody Map<String,Object> questionCandidates(@RequestBody QuestionCandidates input) {
        return adminQuestions(input.fieldId(),input.knowledge(),input.questionType(),input.answerStageId(),"","",
                input.searchParam()==null?"0":input.searchParam(),Math.max(1,input.page()),input.excludedIds());
    }

    @RequestMapping(value = "/admin/fields", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> adminFields(
            @RequestParam(value = "page", required = false, defaultValue = "1") int page) {
        Page<Field> pageModel = new Page<Field>();
        pageModel.setPageNo(page);
        pageModel.setPageSize(8);
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("items", questionService.getAllField(pageModel));
        payload.put("page", buildPagePayload(pageModel));
        return payload;
    }

    @RequestMapping(value = "/admin/question-catalog", method = RequestMethod.GET)
    public @ResponseBody com.extr.service.QuestionCatalogService.Catalog adminQuestionCatalog() {
        return questionCatalog.catalog();
    }

    public record CatalogState(Boolean enabled) {}

    @RequestMapping(value = "/admin/question-catalog/{type}/{id}/state", method = RequestMethod.PUT)
    public @ResponseBody Message adminQuestionCatalogState(@PathVariable String type, @PathVariable int id,
            @RequestBody CatalogState request) {
        return catalogChange(() -> {
            if (request == null || request.enabled() == null)
                throw new IllegalArgumentException("请选择需要设置的状态");
            questionCatalog.setState(type, id, request.enabled());
        });
    }

    public record CatalogMemo(String memo) {}

    @RequestMapping(value = "/admin/question-catalog/{type}/{id}/memo", method = RequestMethod.PUT)
    public @ResponseBody Message adminQuestionCatalogMemo(@PathVariable String type, @PathVariable int id,
            @RequestBody CatalogMemo request) {
        return catalogChange(() -> {
            if (request == null) throw new IllegalArgumentException("请填写目录说明");
            questionCatalog.updateMemo(type, id, request.memo());
        });
    }

    private Message catalogChange(Runnable action) {
        Message message = new Message();
        try {
            action.run();
        } catch (IllegalArgumentException error) {
            message.setResult("error");
            message.setMessageInfo(error.getMessage());
        }
        return message;
    }

    @RequestMapping(value = "/admin/fields", method = RequestMethod.POST)
    public @ResponseBody Message adminFieldCreate(@RequestBody Field field) {
        return catalogChange(() -> questionCatalog.addField(field.getFieldName(), field.getMemo()));
    }

    @RequestMapping(value = "/admin/fields/{fieldId}", method = RequestMethod.DELETE)
    public @ResponseBody Message adminFieldDelete(@PathVariable("fieldId") int fieldId) {
        return catalogChange(() -> questionCatalog.setState("fields", fieldId, false));
    }

    @RequestMapping(value = "/admin/points/{fieldId}", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> adminPoints(
            @PathVariable("fieldId") int fieldId,
            @RequestParam(value = "page", required = false, defaultValue = "1") int page,
            @RequestParam(value = "pageSize", required = false, defaultValue = "8") int pageSize) {
        Page<KnowledgePoint> pageModel = new Page<KnowledgePoint>();
        pageModel.setPageNo(page);
        pageModel.setPageSize(Math.max(1, Math.min(pageSize, 200)));
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("fieldId", Integer.valueOf(fieldId));
        payload.put("fieldList", questionService.getAllField(null));
        payload.put("items", questionService.getKnowledgePointByFieldId(fieldId, pageModel));
        payload.put("page", buildPagePayload(pageModel));
        return payload;
    }

    @RequestMapping(value = "/admin/points", method = RequestMethod.POST)
    public @ResponseBody Message adminPointCreate(@RequestBody KnowledgePoint point) {
        return catalogChange(() -> questionCatalog.addPoint(point.getPointName(), point.getMemo()));
    }

    @RequestMapping(value = "/admin/points/{pointId}", method = RequestMethod.DELETE)
    public @ResponseBody Message adminPointDelete(@PathVariable("pointId") int pointId) {
        return catalogChange(() -> questionCatalog.setState("points", pointId, false));
    }

    @RequestMapping(value = "/admin/answer-stages", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> adminAnswerStages(
            @RequestParam(value = "page", required = false, defaultValue = "1") int page,
            @RequestParam(value = "pageSize", required = false, defaultValue = "8") int pageSize) {
        Page<AnswerStage> pageModel = new Page<AnswerStage>();
        pageModel.setPageNo(page);
        pageModel.setPageSize(Math.max(1, Math.min(pageSize, 200)));
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("items", questionService.getAnswerStageList(pageModel));
        payload.put("page", buildPagePayload(pageModel));
        return payload;
    }

    @RequestMapping(value = "/admin/answer-stages", method = RequestMethod.POST)
    public @ResponseBody Message adminAnswerStageCreate(@RequestBody AnswerStage answerStage) {
        return catalogChange(() -> questionCatalog.addStage(answerStage.getStageName(), answerStage.getMemo(),
                getCurrentUser().getUserid()));
    }

    @RequestMapping(value = "/admin/answer-stages/{stageId}", method = RequestMethod.DELETE)
    public @ResponseBody Message adminAnswerStageDelete(@PathVariable("stageId") int stageId) {
        return catalogChange(() -> questionCatalog.setState("stages", stageId, false));
    }

    @RequestMapping(value = "/admin/question-answer-stage/{questionId}", method = RequestMethod.GET)
    public @ResponseBody Message adminQuestionAnswerStage(
            @PathVariable("questionId") int questionId) {
        Message message = new Message();
        message.setObject(questionService.getQuestionAnswerStageByQuestionId(questionId));
        return message;
    }

    @RequestMapping(value = "/admin/question-detail4add", method = RequestMethod.POST)
    public @ResponseBody List<QuestionQueryResult> adminQuestionDetailForAdd(
            @org.springframework.web.bind.annotation.RequestBody List<Integer> idList,
            HttpServletRequest request) {
        Set<Integer> idSet = new TreeSet<Integer>(idList);
        List<Integer> orderedIdList = new ArrayList<Integer>(idSet);
        List<QuestionQueryResult> returnList = examService
                .getQuestionDescribeListByIdList(orderedIdList);
        String baseUrl = buildBaseUrl(request);
        for (QuestionQueryResult question : returnList) {
            QuestionAdapter adapter = new QuestionAdapter(question, baseUrl);
            question.setContent(adapter.getStringFromXML());
        }
        return returnList;
    }

    @RequestMapping(value = "/admin/files/question-upload", method = RequestMethod.POST)
    public @ResponseBody String adminUploadQuestionFile(
            HttpServletRequest request, HttpServletResponse response) {
        UserInfo userInfo = getCurrentUser();
        List<String> filePathList = new ArrayList<String>();
        try {
            filePathList = FileUploadUtil.uploadFile(request, response,
                    userInfo == null ? null : userInfo.getUsername());
        } catch (IllegalArgumentException e) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "上传失败，请重新选择文件后重试");
        }

        if (filePathList == null || filePathList.size() == 0) {
            return "系统错误";
        }

        return filePathList.get(0);
    }

    @RequestMapping(value = "/admin/files/question-image-upload", method = RequestMethod.POST)
    public @ResponseBody String adminUploadQuestionImage(
            HttpServletRequest request, HttpServletResponse response) {
        UserInfo userInfo = getCurrentUser();
        List<String> filePathList = new ArrayList<String>();
        try {
            filePathList = FileUploadUtil.uploadImg(request, response,
                    userInfo == null ? null : userInfo.getUsername());
        } catch (IllegalArgumentException e) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "上传失败，请重新选择文件后重试");
        }

        if (filePathList == null || filePathList.size() == 0) {
            return "系统错误";
        }

        return filePathList.get(0);
    }

    @RequestMapping(value = "/student/files/question-image-upload", method = RequestMethod.POST)
    public @ResponseBody String studentUploadQuestionImage(
            HttpServletRequest request, HttpServletResponse response) {
        UserInfo userInfo = getCurrentUser();
        List<String> filePathList = new ArrayList<String>();
        try {
            filePathList = FileUploadUtil.uploadImg(request, response,
                    userInfo == null ? null : userInfo.getUsername());
        } catch (IllegalArgumentException e) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "上传失败，请重新选择文件后重试");
        }

        if (filePathList == null || filePathList.size() == 0) {
            return "系统错误";
        }

        return filePathList.get(0);
    }

    @RequestMapping(value = "/admin/question-template", method = RequestMethod.GET)
    public @ResponseBody ResponseEntity<byte[]> adminQuestionTemplate() {
        try {
            byte[] data = com.extr.file.util.ArmTemplate.create(questionCatalog.catalog());
            org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
            headers.setContentType(MediaType
                    .parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
            headers.setContentDisposition(ContentDisposition.attachment()
                    .filename("题目导入模板.xlsx", StandardCharsets.UTF_8).build());
            return new ResponseEntity<byte[]>(data, headers, HttpStatus.OK);
        } catch (Exception e) {
            e.printStackTrace();
            return new ResponseEntity<byte[]>(new byte[0],
                    org.springframework.http.HttpStatus.NOT_FOUND);
        }
    }

    @RequestMapping(value = "/admin/questions/import/{fieldId}", method = RequestMethod.POST)
    public @ResponseBody Message adminQuestionImport(
            @RequestBody String filePath,
            @PathVariable("fieldId") int fieldId,
            @RequestParam(defaultValue = "true") boolean importImages) {
        return checkImport(fieldId, new QuestionDuplicateCheck.ImportRequest(filePath,importImages,null,null),true);
    }

    @RequestMapping(value = "/admin/questions/import/{fieldId}/review", method = RequestMethod.POST)
    public @ResponseBody Message adminQuestionReview(@PathVariable("fieldId") int fieldId,
            @RequestBody QuestionDuplicateCheck.ImportRequest request) {
        return checkImport(fieldId,request,false);
    }

    private Message checkImport(int fieldId, QuestionDuplicateCheck.ImportRequest request, boolean legacy) {
        Message message = new Message();
        UserInfo userInfo = getCurrentUser();
        try {
            var outcome = questionService.uploadQuestions(request,userInfo.getUsername(),userInfo.getUserid(),fieldId,legacy);
            if (outcome.review() != null) {
                message.setResult("review");
                message.setObject(outcome.review());
                if (legacy) message.setMessageInfo("发现相似题目，请刷新导入页面后核对。尚未写入任何题目。");
                else if (request.token()!=null) message.setMessageInfo("题库或导入内容已变化，请重新确认最新结果。");
            } else {
                message.setMessageInfo("已导入 " + outcome.imported() + " 题，跳过 " + outcome.skipped() + " 题");
            }
        } catch (RuntimeException e) {
            message.setResult("error");
            message.setMessageInfo(e instanceof org.springframework.dao.DataAccessException
                    ? "数据库读取失败，本次未导入，请稍后重试" : e.getMessage());
        }
        return message;
    }

    @RequestMapping(value = "/admin/questions/{questionId}", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> adminQuestionDetail(
            @PathVariable("questionId") int questionId) {
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        Question detailQuestion = questionService.getQuestionByQuestionId(questionId);
        if (detailQuestion != null && detailQuestion.getContent() != null) {
            try {
                detailQuestion.setQuestionContent(Object2Xml.toBean(detailQuestion.getContent(), QuestionContent.class));
            } catch (RuntimeException ignored) {
                // Preserve the detail page for older rows with nonstandard XML.
            }
        }
        payload.put("question", detailQuestion);
        payload.put("pointList",
                questionService.getQuestionKnowledgePointListByQuestionId(questionId));
        payload.put("fieldList", questionService.getAllField(null));
        payload.put("questionTypeList", questionService.getQuestionTypeList());
        payload.put("answerStageList", questionService.getAnswerStageList(null));
        return payload;
    }

    @RequestMapping(value = "/admin/questions", method = RequestMethod.POST)
    public @ResponseBody Message adminQuestionCreate(
            @org.springframework.web.bind.annotation.RequestBody Question question,
            @RequestParam(value="reviewToken",required=false) String reviewToken) {
        Message message = new Message();
        UserInfo userInfo = getCurrentUser();
        if (question.getQuestionContent() != null) {
            question.setContent(Object2Xml.toXml(question.getQuestionContent()));
        }
        question.setCreate_time(new Date());
        question.setCreator(userInfo == null ? "0" : String.valueOf(userInfo.getUserid()));
        question.setAnswerStageCreator(userInfo == null ? 0 : userInfo.getUserid());
        try {
            float points = question.getPoints();
            if (points < 1 || points > 1000 || points != (int) points)
                throw new IllegalArgumentException("题目总分须为 1 至 1000 的整数");
            String xml = question.getContent();
            if (xml != null && xml.codePointCount(0, xml.length()) > 2000)
                throw new IllegalArgumentException("题干、选项和图片引用合计超出存储长度，请缩短内容");
            var review = questionService.addQuestion(question,reviewToken);
            if (review != null) {
                message.setResult("review");
                message.setObject(review);
                message.setMessageInfo(reviewToken == null ? "发现相似试题，请核对后保存" : "内容有变化，请重新确认");
                return message;
            }
            message.setGeneratedId(Integer.valueOf(question.getId()));
        } catch (IllegalArgumentException e) {
            message.setResult("error");
            message.setMessageInfo(e.getMessage());
        } catch (Exception e) {
            message.setResult("error");
            message.setMessageInfo(e.getClass().getName());
        }
        return message;
    }

    @RequestMapping(value = "/admin/questions/{questionId}/classification", method = RequestMethod.POST)
    public @ResponseBody Message adminQuestionClassificationUpdate(
            @PathVariable("questionId") int questionId,
            @org.springframework.web.bind.annotation.RequestBody QuestionClassificationParam param) {
        Message message = new Message();
        UserInfo userInfo = getCurrentUser();
        Question question = new Question();
        question.setId(questionId);
		question.setFieldId(param.getFieldId());
		question.setStageName(param.getStageName());
        List<Integer> pointIdList = new ArrayList<Integer>();
        pointIdList.add(Integer.valueOf(param.getPointId()));
        question.setPointList(pointIdList);
		question.setCategoryL1(param.getCategoryL1());
		question.setCategoryL2(param.getCategoryL2());
		question.setCategoryL3(param.getCategoryL3());
        try {
            questionService.updateQuestionPointAndAnswerStage(question,
                    userInfo == null ? 0 : userInfo.getUserid(), param.getAnswerStageId());
        } catch (Exception e) {
            message.setResult(e.getClass().getName());
        }
        return message;
    }

    @RequestMapping(value = "/admin/questions/{questionId}", method = RequestMethod.DELETE)
    public @ResponseBody Message adminQuestionDelete(
            @PathVariable("questionId") int questionId) {
        Message message = new Message();
        try {
            questionService.deleteQuestionByQuestionId(questionId);
        } catch (Exception e) {
            message.setResult(e.getClass().getName());
        }
        return message;
    }

    @RequestMapping(value = "/admin/question-form-meta", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> questionFormMeta() {
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("fieldList", questionService.getAllField(null));
        payload.put("questionTypeList", questionService.getQuestionTypeList());
        payload.put("answerStageList", questionService.getAnswerStageList(null));
        return payload;
    }

    @RequestMapping(value = "/admin/exam-papers", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> adminExamPapers(
            @RequestParam(value = "paperType", required = false, defaultValue = "0") String paperType,
            @RequestParam(value = "page", required = false, defaultValue = "1") int page) {
        Page<ExamPaper> pageModel = new Page<ExamPaper>();
        pageModel.setPageNo(page);
        pageModel.setPageSize(10);
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("paperType", paperType);
        payload.put("items", examService.getExamPaperListByPaperType(paperType, pageModel));
        payload.put("page", buildPagePayload(pageModel));
        return payload;
    }

    @RequestMapping(value = "/admin/exam-papers/{examPaperId}", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> adminExamPaperDetail(
            @PathVariable("examPaperId") int examPaperId) {
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        ExamPaper paper = examService.getExamPaperById(examPaperId);
        examScores.decorate(paper);
        payload.put("paper", paper);
        return payload;
    }

    @SuppressWarnings("unchecked")
    @RequestMapping(value = "/admin/exam-papers/{examPaperId}/content", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> adminExamPaperContent(
            @PathVariable("examPaperId") int examPaperId,
            HttpServletRequest request) {
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        ExamPaper examPaper = examService.getExamPaperById(examPaperId);
        examScores.decorate(examPaper);
        payload.put("paper", examPaper);
        payload.put("items", new ArrayList<Map<String, Object>>());
        if (examPaper == null || examPaper.getContent() == null
                || "".equals(examPaper.getContent().trim())) {
            return payload;
        }
        List<QuestionQueryResult> questionList = Object2Xml.toBean(
                examPaper.getContent(), List.class);
        payload.put("items", renderQuestionItems(questionList, buildBaseUrl(request)));
        return payload;
    }

    @RequestMapping(value = "/admin/exam-papers/{examPaperId}/content", method = RequestMethod.POST)
    public @ResponseBody Message adminExamPaperContentUpdate(
            @PathVariable("examPaperId") int examPaperId,
            @org.springframework.web.bind.annotation.RequestBody LinkedHashMap<Integer, Float> questionPointMap) {
        Message message = new Message();
        if (questionPointMap == null || questionPointMap.isEmpty()) {
            message.setResult("error");
            message.setMessageInfo("试卷至少需要保留一道题");
            return message;
        }
        try {
            ExamPaper current = examService.getExamPaperById(examPaperId);
            if (current == null || current.getStatus() != 0) {
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT, "仅草稿允许修改内容，请复制为新草稿");
            }
            List<Integer> idList = new ArrayList<>(questionPointMap.keySet());
            if (idList.size() > 1000 || idList.stream().anyMatch(id -> id == null || id <= 0))
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "试卷题号无效或超过1000题");
            Map<Integer, QuestionQueryResult> byId = new HashMap<>();
            examService.getQuestionDescribeListByIdList(idList).forEach(q -> byId.putIfAbsent(q.getQuestionId(), q));
            List<QuestionQueryResult> questionList = new ArrayList<>();
            java.math.BigDecimal totalPoint = java.math.BigDecimal.ZERO;
            for (Integer id : idList) {
                QuestionQueryResult question = byId.get(id);
                Float point = questionPointMap.get(id);
                if (question == null || point == null || !Float.isFinite(point) || point <= 0 || point > 1000)
                    throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "存在无效题目或分值，单题分值须大于0且不超过1000");
                var decimal = com.extr.service.ExamScoreService.decimal(point);
                if (decimal.stripTrailingZeros().scale() > 1)
                    throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "单题分值最多保留一位小数");
                question.setQuestionPoint(point);
                totalPoint = totalPoint.add(decimal);
                questionList.add(question);
            }
            ExamPaper examPaper = new ExamPaper();
            examPaper.setId(examPaperId);
            examPaper.setContent(Object2Xml.toXml(questionList));
            examPaper.setTotal_point(totalPoint.floatValue());
            examService.updateExamPaper(examPaper);
        } catch (org.springframework.web.server.ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            message.setResult(e.getClass().getName());
            message.setMessageInfo(e.getMessage());
        }
        return message;
    }

    @RequestMapping(value = "/admin/exam-papers", method = RequestMethod.POST)
    public @ResponseBody Message adminExamPaperCreate(
            @org.springframework.web.bind.annotation.RequestBody PaperCreatorParam param) {
        Message message = new Message();
        UserInfo userInfo = getCurrentUser();
        ExamPaper examPaper = new ExamPaper();
        examPaper.setName(param.getPaperName());
        examPaper.setDuration(param.getTime());
        examPaper.setPass_point(param.getPassPoint());
        examPaper.setPaper_type(param.getPaperType());
        examPaper.setCreator(userInfo == null ? "0" : String.valueOf(userInfo.getUserid()));
        examPaper.setTotal_point(param.getPaperPoint());
        examPaper.setScaledScore(param.isScaledScore());
        examPaper.setAiGrading(param.isAiGrading());
        if (param.getQuestionKnowledgePointRate() == null
                || param.getQuestionKnowledgePointRate().size() == 0) {
            try {
                examService.insertExamPaper(examPaper);
                message.setGeneratedId(Integer.valueOf(examPaper.getId()));
            } catch (org.springframework.web.server.ResponseStatusException e) {
                throw e;
            } catch (Exception e) {
                message.setResult(e.getClass().getName());
            }
            return message;
        }
        List<Integer> idList = new ArrayList<Integer>();
        HashMap<Integer, Float> knowledgeMap = param.getQuestionKnowledgePointRate();
        Iterator<Integer> it = knowledgeMap.keySet().iterator();
        while (it.hasNext()) {
            idList.add(it.next());
        }
        HashMap<Integer, HashMap<Integer, List<com.extr.domain.question.QuestionStruts>>> questionMap = questionService
                .getQuestionStrutsMap(idList);
        try {
            examService.createExamPaper(questionMap, param.getQuestionTypeNum(),
                    param.getQuestionTypePoint(), param.getQuestionKnowledgePointRate(),
                    examPaper);
            message.setGeneratedId(Integer.valueOf(examPaper.getId()));
        } catch (Exception e) {
            message.setResult(e.getClass().getName());
            message.setMessageInfo(e.getMessage());
        }
        return message;
    }

    @RequestMapping(value = "/admin/exam-papers/{examPaperId}", method = RequestMethod.POST)
    public @ResponseBody Message adminExamPaperUpdate(
            @PathVariable("examPaperId") int examPaperId,
            @RequestBody com.extr.controller.domain.ExamPaperUpdate update) {
        Message message = new Message();
        message.setObject(examService.updateDraftProperties(examPaperId, update));
        return message;
    }

    @Autowired
    private com.extr.service.ExamAudienceService examAudienceService;
    @Autowired private com.extr.service.ExamScoreService examScores;

    @RequestMapping(value = "/admin/exam-papers/{examPaperId}/publish", method = RequestMethod.POST)
    public @ResponseBody Object adminExamPaperPublish(@PathVariable int examPaperId,
            @RequestBody com.extr.service.ExamAudienceService.Selection selection) {
        return examAudienceService.save(examPaperId,selection,true,getCurrentUser().getUserid());
    }

    @Autowired private com.extr.service.ExamLifecycleService lifecycle;
    @RequestMapping(value = "/admin/exam-papers/{examPaperId}/offline", method = RequestMethod.POST)
    public @ResponseBody Object adminExamPaperOffline(@PathVariable int examPaperId) {
        return lifecycle.end(examPaperId,"管理员结束考试",getCurrentUser().getUserid());
    }

    @RequestMapping(value = "/admin/exam-papers/{examPaperId}", method = RequestMethod.DELETE)
    public @ResponseBody Object adminExamPaperDelete(@PathVariable int examPaperId) { return lifecycle.removeDraft(examPaperId); }

    @RequestMapping(value = "/student/comment-list/{questionId}/{index}/{indexId}", method = RequestMethod.GET)
    public @ResponseBody Message studentCommentList(
            @PathVariable("questionId") int questionId,
            @PathVariable("index") int index,
            @PathVariable("indexId") int indexId) {
        categoryAccess.requireQuestions(getCurrentUser(),List.of(questionId));
        if (index <= 0) {
            index = 1;
        }
        Message msg = new Message();
        msg.setMessageInfo("not-has-next");
        Page<Comment> page = new Page<Comment>();
        if (index == 1) {
            page.setPageNo(index);
            page.setPageSize(6);
        } else {
            index = index + 2;
            page.setPageNo(index);
            page.setPageSize(2);
        }
        try {
            List<Comment> commentList = commentService.getCommentByQuestionId(questionId,
                    indexId, page);
            Comments comments = new Comments();
            comments.setComments(commentList);
            comments.setSize(page.getTotalRecord());
            if (page.getTotalRecord() > page.getPageSize() * index) {
                msg.setMessageInfo("has-next");
            }
            msg.setObject(comments);
        } catch (Exception e) {
            msg.setResult(e.getClass().getName());
        }
        return msg;
    }

    @RequestMapping(value = "/student/submit-comment", method = RequestMethod.POST)
    public @ResponseBody Message studentSubmitComment(
            @org.springframework.web.bind.annotation.RequestBody Comment comment) {
        Message msg = new Message();
        UserInfo userInfo = (UserInfo) org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication().getPrincipal();
        categoryAccess.requireQuestions(getCurrentUser(),List.of(comment.getQuestionId()));
        if (!TextLengthValidator.isRequiredTextValid(comment.getContentMsg())) {
            msg.setResult("error");
            msg.setMessageInfo(TextLengthValidator.message("评论"));
            return msg;
        }
        try {
            comment.setUserId(userInfo.getUserid());
            commentService.addComment(comment);
        } catch (Exception e) {
            msg.setResult(e.getClass().getName());
        }
        return msg;
    }

    @RequestMapping(value = "/admin/users", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> adminUsers(
            @RequestParam(value = "roleId", required = false, defaultValue = "3") int roleId,
            @RequestParam(value = "page", required = false, defaultValue = "1") int page,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "") String department,
            @RequestParam(defaultValue = "false") boolean unassigned) {
        userAccessPolicy.requireAllowedRoleList(roleId);
        search = search.strip();
        department = department.strip();
        if (search.length() > 100 || department.length() > 40 || (unassigned && !department.isEmpty())) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "人员筛选条件无效");
        }
        Page<User> pageModel = new Page<User>();
        pageModel.setPageNo(page);
        pageModel.setPageSize(20);
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("roleId", Integer.valueOf(roleId));
        var members = userService.getUserListByRoleId(roleId, pageModel, search, department, unassigned);
        payload.put("items", members);
        Map<Integer,Object> access = new LinkedHashMap<>();
        if(roleId==3) for(var member:members) access.put(member.getId(),categoryAccess.access(member.getId()));
        payload.put("categoryAccess",access);
        payload.put("page", buildPagePayload(pageModel));
        return payload;
    }

    @RequestMapping(value = "/admin/system-config", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> adminSystemConfig(
            @RequestParam(value = "page", required = false, defaultValue = "1") int page) {
        Page<User> pageModel = new Page<User>();
        pageModel.setPageNo(page);
        pageModel.setPageSize(20);
        List<User> admins = userService.getUserListByRoleId(1, pageModel);
        int adminCount = pageModel.getTotalRecord();
        if (adminCount == 0 && admins != null) {
            adminCount = admins.size();
            pageModel.setTotalRecord(adminCount);
        }
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("backupSupported", Boolean.FALSE);
        payload.put("backupMessage", "暂不支持在页面发起备份，如需备份请联系系统维护人员。");
        payload.put("adminCount", Integer.valueOf(adminCount));
        payload.put("admins", admins);
        payload.put("page", buildPagePayload(pageModel));
        return payload;
    }

    @RequestMapping(value = "/admin/users", method = RequestMethod.POST)
    public @ResponseBody Message adminUserCreate(
            @org.springframework.web.bind.annotation.RequestBody User user, HttpServletResponse response) {
        UserInfo userInfo = getCurrentUser();
        if (user.getUsername() == null) {
            return createNamedAccount(user, false, String.valueOf(userInfo.getUserid()), response);
        }
        user.setCreate_date(new Date());
        user.setFieldId(0);
        user.setCreator(userInfo == null ? "0" : String.valueOf(userInfo.getUserid()));
        Message message = new Message();
        if (!validateUserText(user, message)) {
            return message;
        }
        String password = user.getPassword() + "{" + user.getUsername() + "}";
        String resultPassword = new StandardPasswordEncoderForSha1().encode(password);
        user.setPassword(resultPassword);
        user.setEnabled("1");
        try {
            user.setCreator(userInfo == null ? "0" : String.valueOf(userInfo.getUserid()));
            userService.addUser(user);
        } catch (org.springframework.web.server.ResponseStatusException error) {
            throw error;
        } catch (Exception e) {
            if ("duplicate-username".equals(e.getMessage())) {
                message.setResult(e.getMessage());
                message.setMessageInfo("用户名：" + user.getUsername() + "已经存在");
            } else {
                message.setResult("错误！" + e.getClass().getName());
            }
        }
        return message;
    }

    public record MemberRoleUpdate(int roleId) {}

    @RequestMapping(value = "/admin/admins/{userId}/role", method = RequestMethod.PUT)
    public @ResponseBody ResponseEntity<Map<String, String>> adminChangeMemberRole(@PathVariable int userId,
            @RequestBody MemberRoleUpdate change) {
        try {
            memberRoles.change(userId, change.roleId());
            return ResponseEntity.ok(Map.of("result", "success"));
        } catch (org.springframework.web.server.ResponseStatusException ex) {
            return ResponseEntity.status(ex.getStatusCode())
                    .body(Map.of("result", "error", "messageInfo", ex.getReason()));
        }
    }

    @RequestMapping(value = "/admin/admins", method = RequestMethod.POST)
    public @ResponseBody Message adminAdminCreate(
            @org.springframework.web.bind.annotation.RequestBody User user, HttpServletResponse response) {
        UserInfo userInfo = getCurrentUser();
        if (user.getUsername() == null) {
            return createNamedAccount(user, true, String.valueOf(userInfo.getUserid()), response);
        }
        user.setCreate_date(new Date());
        user.setFieldId(0);
        user.setCreator(userInfo == null ? "0" : String.valueOf(userInfo.getUserid()));
        Message message = new Message();
        if (!validateUserText(user, message)) {
            return message;
        }
        String password = user.getPassword() + "{" + user.getUsername() + "}";
        String resultPassword = new StandardPasswordEncoderForSha1().encode(password);
        user.setPassword(resultPassword);
        user.setEnabled("1");
        try {
            user.setCreator(userInfo == null ? "0" : String.valueOf(userInfo.getUserid()));
            userService.addAdmin(user);
        } catch (org.springframework.web.server.ResponseStatusException error) {
            throw error;
        } catch (Exception e) {
            if ("duplicate-username".equals(e.getMessage())) {
                message.setResult(e.getMessage());
                message.setMessageInfo("用户名：" + user.getUsername() + "已经存在");
            } else {
                message.setResult("错误！" + e.getClass().getName());
            }
        }
        return message;
    }

    @RequestMapping(value = "/admin/users/{userId}/disable", method = RequestMethod.POST)
    public @ResponseBody Message adminUserDisable(@PathVariable("userId") int userId) {
        userAccessPolicy.requireManageableUser(userId);
        Message message = new Message();
        try {
            userService.disableUser(userId);
        } catch (Exception e) {
            message.setResult(e.getClass().getName());
        }
        return message;
    }

    @RequestMapping(value = "/admin/users/{userId}/enable", method = RequestMethod.POST)
    public @ResponseBody Message adminUserEnable(@PathVariable("userId") int userId) {
        userAccessPolicy.requireManageableUser(userId);
        Message message = new Message();
        try {
            User user = new User();
            user.setId(userId);
            user.setEnabled("1");
            userService.updateUser(user, null);
        } catch (Exception e) {
            message.setResult(e.getClass().getName());
        }
        return message;
    }

    @RequestMapping(value = "/student/practice/by-point/{knowledgePointId}/{questionTypeId}", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> practiceByPoint(
            @PathVariable("knowledgePointId") int knowledgePointId,
            @PathVariable("questionTypeId") int questionTypeId,
            HttpServletRequest request) {
        categoryAccess.requirePoint(getCurrentUser(), knowledgePointId);
        List<QuestionQueryResult> questions = questionMapper.getScopedLegacyQuestions(List.of(knowledgePointId), questionTypeId, 0);
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("practiceName", "强化练习");
        payload.put("fieldName", resolveFieldName(questions));
        payload.put("questionTypeName", resolveQuestionTypeName(questionTypeId));
        payload.put("knowledgePointId", Integer.valueOf(knowledgePointId));
        payload.put("questionTypeId", Integer.valueOf(questionTypeId));
        payload.put("amount", Integer.valueOf(questions.size()));
        payload.put("finishedQuestionIds",
                loadFinishedQuestionIds(knowledgePointId, questionTypeId));
        payload.put("items", renderPracticeItems(questions, buildBaseUrl(request)));
        return payload;
    }

    @RequestMapping(value = "/student/practice/by-stage/{answerStageId}/{questionTypeId}", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> practiceByStage(
            @PathVariable("answerStageId") int answerStageId,
            @PathVariable("questionTypeId") int questionTypeId,
            HttpServletRequest request) {
        var scope = categoryAccess.points(getCurrentUser()).stream().map(KnowledgePoint::getPointId).toList();
        List<QuestionQueryResult> questions = scope.isEmpty() ? List.of() : questionMapper.getScopedLegacyQuestions(scope, questionTypeId, answerStageId);
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("practiceName", "答题人阶段强化练习");
        payload.put("fieldName", "答题人阶段");
        payload.put("questionTypeName", resolveQuestionTypeName(questionTypeId));
        payload.put("answerStageId", Integer.valueOf(answerStageId));
        payload.put("questionTypeId", Integer.valueOf(questionTypeId));
        payload.put("amount", Integer.valueOf(questions.size()));
        payload.put("items", renderPracticeItems(questions, buildBaseUrl(request)));
        return payload;
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor=Exception.class)
    @RequestMapping(value = "/student/practice/submit", method = RequestMethod.POST)
    public @ResponseBody Map<String,Object> submitPractice(@RequestBody QuestionHistory answer,HttpServletRequest request) throws Exception {
        return submitQuestionTraining("practice",answer,request);
    }

    @SuppressWarnings("unchecked")
    @RequestMapping(value = "/student/exams/{examPaperId}", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> examPayload(
            @PathVariable("examPaperId") int examPaperId,
            @RequestHeader(value = "X-Exam-Entry-Id", required = false) String entryId,
            HttpServletRequest request) {
        int userId = getCurrentUser().getUserid();
        HttpSession session = request.getSession();
        synchronized (session) {
            examSessionGuard.requireCanEnter(session, userId, examPaperId);
            try {
                var result = memberExamService.load(examPaperId, userId, buildBaseUrl(request), entryId);
                examSessionGuard.entered(session, userId, result);
                return result;
            } catch (org.springframework.web.server.ResponseStatusException error) {
                if (error.getStatusCode().value() == 403 || error.getStatusCode().value() == 404)
                    examSessionGuard.clear(session);
                throw error;
            }
        }
    }

    @SuppressWarnings("unchecked")
    @RequestMapping(value = "/student/exams/submit", method = RequestMethod.POST)
    public @ResponseBody Map<String, Object> submitExam(
            @org.springframework.web.bind.annotation.RequestBody ExamFinishParam examFinishParam,
            HttpServletRequest request) {
        var finished = memberExamService.submit(examFinishParam.getExam_history_id(), examFinishParam.getRevision(),
                examFinishParam.getAs(), getCurrentUser().getUserid());
        examSessionGuard.completed(request.getSession(false), getCurrentUser().getUserid(), finished.history().getHistId());
        Map<String, Object> payload = buildExamResultPayload(finished.history().getExamPaperId());
        payload.put("result", "success");
        payload.put("timeExpired", finished.timeExpired());
        return payload;
    }

    @RequestMapping(value = "/student/exams/{examPaperId}/result", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> examResult(
            @PathVariable("examPaperId") int examPaperId,
            @RequestParam(required = false) Integer historyId) {
        return buildExamResultPayload(examPaperId, historyId);
    }

    @SuppressWarnings("unchecked")
    @RequestMapping(value = "/student/exams/{examPaperId}/report", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> examReport(
            @PathVariable("examPaperId") int examPaperId,
            @RequestParam(required = false) Integer historyId,
            HttpServletRequest request) {
        UserInfo userInfo = getCurrentUser();
        ExamHistory examHistory = memberExamService.historyForReport(userInfo.getUserid(), examPaperId, historyId);
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("examPaperId", Integer.valueOf(examPaperId));
        payload.put("submitted", Boolean.valueOf(examHistory != null
                && examHistory.getSubmitTime() != null));
        payload.put("items", new ArrayList<Map<String, Object>>());
        if (examHistory == null || examHistory.getSubmitTime() == null) {
            return payload;
        }

        List<QuestionQueryResult> questionList = Object2Xml.toBean(
                examHistory.getContent(), List.class);
        HashMap<Integer, AnswerSheetItem> answerSheet = memberExamService.answers(examHistory);
        var report = memberExamService.reportGrades(examHistory, questionList, answerSheet);
        var basis = memberExamService.scoreBasis(examHistory, examService.getExamPaperById(examPaperId));
        boolean pendingGrade = "pending".equals(report.status());
        payload.put("gradingStatus", report.status());
        payload.put("pointGet", pendingGrade ? null : basis.finalScore(report.total()));
        basis.describe(payload, pendingGrade ? null : report.total());
        payload.put("historyId", examHistory.getHistId());
        payload.put("feedback", memberExamService.feedback(examHistory.getHistId()));
        payload.put("statistics", report.statistics());
        payload.put("knowledgeStats", report.knowledgeStats());
        payload.put("passed", !pendingGrade && basis.passed(report.total()));
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        String baseUrl = buildBaseUrl(request);
        for (QuestionQueryResult question : questionList) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            AnswerSheetItem answerSheetItem = answerSheet.get(Integer
                    .valueOf(question.getQuestionId()));
            item.put("question", question);
            item.put("answerSheetItem", answerSheetItem);
            item.put("score", report.questions().get(question.getQuestionId()));
            item.put("html", new QuestionAdapter(answerSheetItem, question,
                    baseUrl).getReportStringFromXML());
            items.add(item);
        }
        payload.put("items", items);
        return payload;
    }

    private String resolveFieldName(List<QuestionQueryResult> questions) {
        if (questions == null || questions.isEmpty()) {
            return "";
        }
        String pointName = questions.get(0).getPointName();
        if (pointName == null) {
            return "";
        }
        String[] parts = pointName.split(">");
        if (parts.length > 1) {
            return parts[1];
        }
        return pointName;
    }

    private String resolveQuestionTypeName(int questionTypeId) {
        List<QuestionType> questionTypeList = questionService.getQuestionTypeList();
        for (QuestionType questionType : questionTypeList) {
            if (questionType.getId() == questionTypeId) {
                return questionType.getName();
            }
        }
        return "";
    }

    private boolean storePracticeHistory(QuestionHistory questionHistory)
            throws Exception {
        return updatePracticeHistory(questionHistory).right();
    }

    private record PracticeStored(boolean right, int bucket) { }

    private PracticeStored updatePracticeHistory(QuestionHistory answer) throws Exception {
        return updatePracticeHistories(List.of(answer)).get(0);
    }

    private List<PracticeStored> updatePracticeHistories(List<QuestionHistory> answers) throws Exception {
        int userId = getCurrentUser().getUserid();
        UserQuestionHistory previous = questionService.getUserQuestionHistoryByUserId(userId);
        boolean isNew = previous == null;
        if (isNew) { previous = new UserQuestionHistory(); previous.setUserId(userId); }
        Map<Integer, Map<Integer, QuestionHistory>> history = previous.getHistory();
        if (history == null) history = new HashMap<>();
        List<PracticeStored> stored = new ArrayList<>();
        Date now = new Date();
        for (QuestionHistory answer : answers) {
            boolean subjective = answer.getQuestionTypeId() >= 5;
            boolean selfMarked = subjective && "self_marked".equals(answer.getGradingStatus());
            boolean right = selfMarked ? answer.isRight() : !subjective && com.extr.service.PracticeGrading.matches(answer);
            answer.setGradingStatus(subjective ? (selfMarked ? "self_marked" : "self_review") : "auto");
            answer.setTime(now); answer.setRight(right);
            int id = answer.getQuestionId();
            // All submission paths share this transaction and user lock. A review only changes grading.
            QuestionHistory prior = findTrainingHistory(previous, id);
            int attempts = prior == null ? 0 : prior.recordedAttempts();
            answer.recordAttempts(selfMarked ? attempts : attempts + 1);
            boolean keepWrong = history.getOrDefault(0, Collections.emptyMap()).containsKey(id);
            int bucket = subjective && !selfMarked ? (keepWrong ? 0 : -1) : right ? 1 : 0;
            for (var values : history.values()) if (values != null) values.remove(id);
            history.computeIfAbsent(bucket, key -> new TreeMap<>()).put(id, answer);
            stored.add(new PracticeStored(right, bucket));
        }
        previous.setModifyTime(now); previous.setHistory(history);
        // All answers share the existing user-history XML row: serialize and write once.
        if (isNew) questionService.addUserQuestionHistory(previous);
        else questionService.updateUserQuestionHistory(previous);
        return stored;
    }

    private List<Integer> loadFinishedQuestionIds(int knowledgePointId,
            int questionTypeId) {
        UserInfo userInfo = getCurrentUser();
        UserQuestionHistory history = categoryAccess.visibleHistory(questionService
                .getUserQuestionHistoryByUserId(userInfo.getUserid()),userInfo);
        Map<Integer, QuestionHistory> rightMap = new TreeMap<Integer, QuestionHistory>();
        Map<Integer, QuestionHistory> wrongMap = new TreeMap<Integer, QuestionHistory>();
        Map<Integer, QuestionHistory> otherMap = new TreeMap<Integer, QuestionHistory>();
        List<QuestionHistory> questionHistoryList = new ArrayList<QuestionHistory>();
        List<Integer> finishedIds = new ArrayList<Integer>();
        if (history != null && history.getHistory() != null) {
            if (history.getHistory().containsKey(Integer.valueOf(0))) {
                wrongMap = history.getHistory().get(Integer.valueOf(0));
                appendMatchedHistory(questionHistoryList, wrongMap,
                        knowledgePointId, questionTypeId);
            }
            if (history.getHistory().containsKey(Integer.valueOf(1))) {
                rightMap = history.getHistory().get(Integer.valueOf(1));
                appendMatchedHistory(questionHistoryList, rightMap,
                        knowledgePointId, questionTypeId);
            }
            if (history.getHistory().containsKey(Integer.valueOf(-1))) {
                otherMap = history.getHistory().get(Integer.valueOf(-1));
                appendMatchedHistory(questionHistoryList, otherMap,
                        knowledgePointId, questionTypeId);
            }
        }

        Collections.sort(questionHistoryList);
        for (QuestionHistory questionHistory : questionHistoryList) {
            finishedIds.add(Integer.valueOf(questionHistory.getQuestionId()));
        }
        return finishedIds;
    }

    private void appendMatchedHistory(List<QuestionHistory> target,
            Map<Integer, QuestionHistory> source, int knowledgePointId,
            int questionTypeId) {
        Iterator<Integer> iterator = source.keySet().iterator();
        while (iterator.hasNext()) {
            Integer key = iterator.next();
            QuestionHistory questionHistory = source.get(key);
            if (questionHistory.getPointId() == knowledgePointId
                    && questionHistory.getQuestionTypeId() == questionTypeId) {
                target.add(questionHistory);
            }
        }
    }

    private List<Map<String, Object>> renderQuestionItems(
            List<QuestionQueryResult> questions, String baseUrl) {
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (QuestionQueryResult question : questions) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("question", question);
            item.put("html", new QuestionAdapter(question, baseUrl).getStringFromXML());
            items.add(item);
        }
        return items;
    }

    private record PracticeQuestionView(int questionId, int questionTypeId, int knowledgePointId,
            String pointName, float questionPoint) { }

    /** Practice clients receive display metadata and question HTML only. */
    private List<Map<String, Object>> renderPracticeItems(
            List<QuestionQueryResult> questions, String baseUrl) {
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (QuestionQueryResult question : questions) {
            var view = new PracticeQuestionView(question.getQuestionId(), question.getQuestionTypeId(),
                    question.getKnowledgePointId(), question.getPointName(), question.getQuestionPoint());
            items.add(Map.of("question", view, "html", new QuestionAdapter(question, baseUrl).getUserExamPaper()));
        }
        return items;
    }

    private Map<String, Object> buildPagePayload(Page<?> page) {
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("pageNo", Integer.valueOf(page.getPageNo()));
        payload.put("pageSize", Integer.valueOf(page.getPageSize()));
        payload.put("totalPage", Integer.valueOf(page.getTotalPage()));
        payload.put("totalRecord", Integer.valueOf(page.getTotalRecord()));
        return payload;
    }

    private boolean validateUserText(User user, Message message) {
        if (user.getUsername() != null) {
            user.setUsername(user.getUsername().trim().toLowerCase(Locale.ROOT));
        }
        if (!TextLengthValidator.isRequiredTextValid(user.getUsername())) {
            message.setResult("error");
            message.setMessageInfo(TextLengthValidator.message("用户名"));
            return false;
        }
        if (!TextLengthValidator.isRequiredTextValid(user.getEmail())) {
            message.setResult("error");
            message.setMessageInfo(TextLengthValidator.message("邮箱"));
            return false;
        }
        if (!TextLengthValidator.isRequiredTextValid(user.getPassword()) || user.getPassword().length() > 40) {
            message.setResult("error");
            message.setMessageInfo("密码须为1至40个字符，且不能全为空格");
            return false;
        }
        return validateOptionalUserText(user, message);
    }

    private static boolean validAccountName(String value) {
        return !value.contains("@") && value.codePoints().noneMatch(Character::isISOControl);
    }

    private boolean validateOptionalUserText(User user, Message message) {
        if (user.getTruename() != null && !validAccountName(user.getTruename().strip())) {
            message.setResult("error");
            message.setMessageInfo("姓名不能包含 @ 或控制字符");
            return false;
        }
        if (!TextLengthValidator.isOptionalTextValid(user.getPhone())) {
            message.setResult("error");
            message.setMessageInfo(TextLengthValidator.message("手机号"));
            return false;
        }
        if (!TextLengthValidator.isOptionalTextValid(user.getDepartment())) {
            message.setResult("error");
            message.setMessageInfo(TextLengthValidator.message("部门"));
            return false;
        }
        return true;
    }

    private Map<String, Object> buildUserPayload(UserInfo userInfo) {
        if (userInfo == null) {
            return null;
        }
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("userid", Integer.valueOf(userInfo.getUserid()));
        payload.put("username", userInfo.getUsername());
        payload.put("trueName", userInfo.getTrueName());
        payload.put("rolesName", userInfo.getRolesName());
        payload.put("authorities", userInfo.getAuthorities().stream()
                .map(authority -> authority.getAuthority()).toList());
        payload.put("enabled", userInfo.getEnabled());
        payload.put("fieldId", Integer.valueOf(userInfo.getFieldId()));
        payload.put("fieldName", categoryAccess.access(userInfo.getUserid()).label());
        payload.put("categoryAccess", categoryAccess.access(userInfo.getUserid()));
        payload.put("email", userInfo.getEmail());
        payload.put("lastLoginTime", userInfo.getLastLoginTime());
        payload.put("loginTime", userInfo.getLoginTime());
        if (userInfo.getUserid() != 0) {
            User profile = userService.getUserById(userInfo.getUserid());
            profile.setPassword(null);
            profile.setFieldName(categoryAccess.access(userInfo.getUserid()).label());
            payload.put("profile", profile);
        }
        return payload;
    }

    private UserInfo resolveUserInfo(Authentication authentication) {
        if (authentication == null) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof UserInfo) {
            return (UserInfo) principal;
        }
        return null;
    }

    private UserInfo getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext()
                .getAuthentication();
        if (authentication == null) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof UserInfo) {
            return (UserInfo) principal;
        }
        return null;
    }

    private void syncLoginTimes(UserInfo userInfo) {
        if (userInfo == null) {
            return;
        }
        Date now = new Date();
        try {
            User update = new User();
            update.setId(userInfo.getUserid());
            update.setLoginTime(now);
            update.setLastLoginTime(userInfo.getLoginTime());
            userService.updateUser(update, null);
            userInfo.setLastLoginTime(userInfo.getLoginTime());
            userInfo.setLoginTime(now);
        } catch (Exception e) {
            // Ignore login timestamp update errors to avoid breaking auth.
        }
    }

    private Map<String, Object> buildExamResultPayload(int examPaperId) {
        return buildExamResultPayload(examPaperId, null);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildExamResultPayload(int examPaperId, Integer historyId) {
        UserInfo userInfo = getCurrentUser();
        ExamPaper examPaper = examService.getExamPaperById(examPaperId);
        ExamHistory examHistory = memberExamService.historyForReport(userInfo.getUserid(), examPaperId, historyId);
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("examPaperId", Integer.valueOf(examPaperId));
        payload.put("paper", memberExamService.safePaper(examHistory, examPaper));
        payload.put("submitted", Boolean.valueOf(examHistory != null
                && examHistory.getSubmitTime() != null));
        payload.put("gradingStatus",examHistory==null?"ungraded":memberExamService.gradingStatus(examHistory.getHistId()));
        var basis = examHistory == null ? null : memberExamService.scoreBasis(examHistory, examPaper);
        boolean hasFinal = examHistory != null && examHistory.getSubmitTime() != null
                && !"pending".equals(payload.get("gradingStatus"));
        Number reportedScore = examHistory == null ? 0f : examHistory.getPointGet();
        if (basis != null && basis.scaled()) reportedScore = hasFinal ? basis.finalScore(reportedScore) : null;
        payload.put("pointGet", reportedScore);
        payload.put("passed", hasFinal && basis.passed(examHistory.getPointGet()));
        if (basis != null) basis.describe(payload, hasFinal ? examHistory.getPointGet() : null);
        payload.put("createTime",
                examHistory == null ? null : formatDate(examHistory.getCreateTime()));
        payload.put("submitTime",
                examHistory == null ? null : formatDate(examHistory.getSubmitTime()));

        Map<String, Map<String, Integer>> knowledgeStats = new LinkedHashMap<>();
        Map<Integer, Boolean> answer = new LinkedHashMap<>();
        payload.put("total", 0);
        payload.put("right", 0);
        payload.put("partial", 0);
        payload.put("wrong", 0);
        payload.put("pending", 0);
        payload.put("unrecorded", 0);
        if (examHistory != null && examHistory.getSubmitTime() != null && examHistory.getContent() != null) {
            List<QuestionQueryResult> questions = Object2Xml.toBean(examHistory.getContent(), List.class);
            var report = memberExamService.reportGrades(examHistory, questions, memberExamService.answers(examHistory));
            payload.put("gradingStatus", report.status());
            boolean pendingGrade = "pending".equals(report.status());
            payload.put("pointGet", pendingGrade && basis.scaled() ? null : basis.finalScore(report.total()));
            payload.put("passed", !pendingGrade && basis.passed(report.total()));
            basis.describe(payload, pendingGrade ? null : report.total());
            payload.put("statistics", report.statistics());
            payload.put("total", report.statistics().total());
            payload.put("right", report.statistics().right());
            payload.put("partial", report.statistics().partial());
            payload.put("wrong", report.statistics().wrong());
            payload.put("pending", report.statistics().pending());
            payload.put("unrecorded", report.statistics().unrecorded());
            report.knowledgeStats().forEach((name, counts) -> knowledgeStats.put(name, Map.of(
                    "sum", counts.total(), "rightTimes", counts.right(), "partialTimes", counts.partial(),
                    "wrongTimes", counts.wrong(), "pendingTimes", counts.pending(), "unrecordedTimes", counts.unrecorded())));
            report.questions().forEach((id, score) -> {
                if ("graded".equals(score.status()) && score.earned() != null) {
                    answer.put(id, score.earned().compareTo(new java.math.BigDecimal(Float.toString(score.maximum()))) == 0
                            && score.earned().signum() > 0);
                }
            });
        }
        payload.put("knowledgeStats", knowledgeStats);
        payload.put("answer", answer);
        return payload;
    }

    private float calculateExamPoint(List<QuestionQueryResult> questionList,
            HashMap<Integer, AnswerSheetItem> answerSheet) {
        float pointGet = 0f;
        if (answerSheet == null) {
            return pointGet;
        }
        for (QuestionQueryResult questionQueryResult : questionList) {
            AnswerSheetItem item = answerSheet.get(Integer
                    .valueOf(questionQueryResult.getQuestionId()));
            if (item != null
                    && questionQueryResult.getAnswer().equals(item.getAnswer())) {
                pointGet += questionQueryResult.getQuestionPoint();
            }
        }
        return pointGet;
    }

    private String resolvePointSummaryName(String pointName) {
        if (pointName == null || pointName.length() == 0) {
            return "";
        }
        String[] segments = pointName.split(">");
        if (segments.length > 1) {
            return segments[1];
        }
        return pointName;
    }

    private String formatDate(Date date) {
        if (date == null) {
            return null;
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(date);
    }

    private List<Map<String, Object>> buildStatisticsResultList(UserInfo userInfo) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        if (userInfo == null) {
            return result;
        }
        UserQuestionHistory uqh = categoryAccess.visibleHistory(questionService
                .getUserQuestionHistoryByUserId(userInfo.getUserid()), userInfo);
        Map<Integer, Map<Integer, QuestionHistory>> history = uqh == null
                || uqh.getHistory() == null ? new HashMap<Integer, Map<Integer, QuestionHistory>>()
                        : uqh.getHistory();
        List<KnowledgePoint> pointList = collectUserCenterKnowledgePoints(userInfo);
        Map<String, Integer> pointStatisticMap = new HashMap<>();
        for (QuestionImproveResult item : wrongQuestionService.countByPointName(pointList)) {
            if (item.getQuestionTypeId() >= 1 && item.getQuestionTypeId() <= 5) {
                pointStatisticMap.merge(item.getQuestionPointName(), item.getAmount(), Integer::sum);
            }
        }
        Map<String, KnowledgePoint> groupByName = new LinkedHashMap<>();
        Map<Integer, String> nameById = new HashMap<>();
        for (KnowledgePoint point : pointList) {
            groupByName.putIfAbsent(point.getPointName(), point);
            nameById.put(point.getPointId(), point.getPointName());
        }
        Map<Integer, QuestionHistory> rightMap = history.containsKey(Integer.valueOf(1))
                ? history.get(Integer.valueOf(1)) : new HashMap<Integer, QuestionHistory>();
        Map<Integer, QuestionHistory> wrongMap = history.containsKey(Integer.valueOf(0))
                ? history.get(Integer.valueOf(0)) : new HashMap<Integer, QuestionHistory>();

        Map<String, Integer> rightByName = countHistoryByPointName(rightMap, nameById);
        Map<String, Integer> wrongByName = countHistoryByPointName(wrongMap, nameById);
        for (KnowledgePoint kp : groupByName.values()) {
            String name = kp.getPointName();
            int rightAmount = rightByName.getOrDefault(name, 0);
            int wrongAmount = wrongByName.getOrDefault(name, 0);
            int amount = pointStatisticMap.getOrDefault(name, 0);
            float rightRate = amount != 0 && rightAmount + wrongAmount != 0
                    ? (float) Math.round((float) rightAmount * 10000f / amount) / 10000f
                    : 0f;
            float finishRate = amount != 0
                    ? (float) Math.round((float) (rightAmount + wrongAmount) * 10000f / amount)
                            / 10000f
                    : 0f;

            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("pointId", Integer.valueOf(kp.getPointId()));
            item.put("pointName", kp.getPointName());
            item.put("amount", Integer.valueOf(amount));
            item.put("rightTimes", Integer.valueOf(rightAmount));
            item.put("wrongTimes", Integer.valueOf(wrongAmount));
            item.put("finishRate", Float.valueOf(finishRate));
            item.put("rightRate", Float.valueOf(rightRate));
            result.add(item);
        }
        return result;
    }

    private List<Map<String, Object>> buildAnswerStageAnalysisList(UserInfo userInfo) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        if (userInfo == null) {
            return result;
        }
        UserQuestionHistory uqh = categoryAccess.visibleHistory(questionService
                .getUserQuestionHistoryByUserId(userInfo.getUserid()), userInfo);
        Map<Integer, Map<Integer, QuestionHistory>> history = uqh == null
                || uqh.getHistory() == null ? new HashMap<Integer, Map<Integer, QuestionHistory>>()
                        : uqh.getHistory();
        Map<Integer, QuestionHistory> rightMap = history.containsKey(Integer.valueOf(1))
                ? history.get(Integer.valueOf(1)) : new HashMap<Integer, QuestionHistory>();
        Map<Integer, QuestionHistory> wrongMap = history.containsKey(Integer.valueOf(0))
                ? history.get(Integer.valueOf(0)) : new HashMap<Integer, QuestionHistory>();
        List<AnswerStage> answerStageList = questionService.getAnswerStageList(null);
        List<Integer> answerStageIdList = new ArrayList<Integer>();
        for (AnswerStage answerStage : answerStageList) {
            answerStageIdList.add(Integer.valueOf(answerStage.getStageId()));
        }
        List<QuestionImproveResult> questionImproveList = categoryAccess.stageCounts(userInfo);

        for (AnswerStage answerStage : answerStageList) {
            Map<String, Object> analysis = new LinkedHashMap<String, Object>();
            analysis.put("knowledgePointId", Integer.valueOf(answerStage.getStageId()));
            analysis.put("knowledgePointName", answerStage.getStageName());

            List<Map<String, Object>> typeAnalysis = new ArrayList<Map<String, Object>>();
            float totalCount = 0f;
            float finishQuestionCount = 0f;
            for (QuestionImproveResult qir : questionImproveList) {
                if (qir.getQuestionPointId() == answerStage.getStageId()) {
                    Map<String, Object> typeItem = new LinkedHashMap<String, Object>();
                    typeItem.put("questionTypeId", Integer.valueOf(qir.getQuestionTypeId()));
                    typeItem.put("questionTypeName", qir.getQuestionTypeName());
                    typeItem.put("restAmount", Integer.valueOf(qir.getAmount()));
                    typeItem.put("rightAmount", Integer.valueOf(0));
                    typeItem.put("wrongAmount", Integer.valueOf(0));
                    totalCount += qir.getAmount();
                    typeAnalysis.add(typeItem);
                }
            }
            for (Map<String, Object> typeItem : typeAnalysis) {
                int questionTypeId = ((Number) typeItem.get("questionTypeId")).intValue();
                int rightAmount = getAnswerStageHistoryAmount(rightMap,
                        answerStage.getStageId(), questionTypeId);
                int wrongAmount = getAnswerStageHistoryAmount(wrongMap,
                        answerStage.getStageId(), questionTypeId);
                int restAmount = ((Number) typeItem.get("restAmount")).intValue();
                typeItem.put("rightAmount", Integer.valueOf(rightAmount));
                typeItem.put("wrongAmount", Integer.valueOf(wrongAmount));
                typeItem.put("restAmount", Integer.valueOf(restAmount - rightAmount - wrongAmount));
                finishQuestionCount += rightAmount + wrongAmount;
            }
            analysis.put("typeAnalysis", typeAnalysis);
            analysis.put("finishRate", Float.valueOf(totalCount == 0f ? 0f
                    : ((float) Math.round(finishQuestionCount * 1000f / totalCount)) / 1000f));
            result.add(analysis);
        }
        return result;
    }

    private List<KnowledgePoint> collectUserCenterKnowledgePoints(UserInfo userInfo) {
        return categoryAccess.points(userInfo);
    }

    private Map<String, Integer> countHistoryByPointName(Map<Integer, QuestionHistory> history,
            Map<Integer, String> nameById) {
        Map<String, Integer> counts = new HashMap<>();
        if (history != null) {
            for (QuestionHistory entry : history.values()) {
                if (entry == null) continue;
                String name = nameById.get(entry.getPointId());
                if (name != null) counts.merge(name, 1, Integer::sum);
            }
        }
        return counts;
    }

    private String buildLabels(List<Map<String, Object>> stats) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < stats.size(); i++) {
            sb.append("\"").append(stats.get(i).get("pointName")).append("\"");
            if (i != stats.size() - 1) {
                sb.append(",");
            }
        }
        return sb.toString();
    }

    private String buildFinishData(List<Map<String, Object>> stats) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < stats.size(); i++) {
            Number finishRate = (Number) stats.get(i).get("finishRate");
            sb.append(finishRate.doubleValue() * 100d);
            if (i != stats.size() - 1) {
                sb.append(",");
            }
        }
        return sb.toString();
    }

    private String buildCorrectData(List<Map<String, Object>> stats) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < stats.size(); i++) {
            Number rightRate = (Number) stats.get(i).get("rightRate");
            sb.append(rightRate.doubleValue() * 100d);
            if (i != stats.size() - 1) {
                sb.append(",");
            }
        }
        return sb.toString();
    }

    private int countHistoryByPoint(Map<Integer, QuestionHistory> historyMap,
            int pointId, int questionTypeId) {
        int amount = 0;
        if (historyMap == null) {
            return amount;
        }
        Iterator<Integer> it = historyMap.keySet().iterator();
        while (it.hasNext()) {
            int key = it.next().intValue();
            QuestionHistory qh = historyMap.get(Integer.valueOf(key));
            if (qh == null) {
                continue;
            }
            if (qh.getPointId() != pointId) {
                continue;
            }
            if (questionTypeId != -1 && qh.getQuestionTypeId() != questionTypeId) {
                continue;
            }
            amount++;
        }
        return amount;
    }

    private int getAnswerStageHistoryAmount(Map<Integer, QuestionHistory> historyMap,
            int answerStageId, int questionTypeId) {
        int amount = 0;
        if (historyMap == null) {
            return amount;
        }
        Iterator<Integer> it = historyMap.keySet().iterator();
        while (it.hasNext()) {
            int key = it.next().intValue();
            QuestionHistory qh = historyMap.get(Integer.valueOf(key));
            if (qh == null || qh.getQuestionTypeId() != questionTypeId) {
                continue;
            }
            QuestionAnswerStage answerStage = questionService
                    .getQuestionAnswerStageByQuestionId(qh.getQuestionId());
            if (answerStage != null && answerStage.getStageId() == answerStageId) {
                amount++;
            }
        }
        return amount;
    }

    private String buildBaseUrl(HttpServletRequest request) {
        StringBuilder builder = new StringBuilder();
        builder.append(request.getScheme()).append("://")
                .append(request.getServerName());
        if (!(request.getScheme().equals("http") && request.getServerPort() == 80)
                && !(request.getScheme().equals("https") && request.getServerPort() == 443)) {
            builder.append(":").append(request.getServerPort());
        }
        builder.append(request.getContextPath()).append("/");
        return builder.toString();
    }
}
