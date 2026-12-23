package com.extr.controller;

import static com.extr.controller.domain.PaperAssembly.*;
import java.util.*;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.extr.security.UserInfo;
import com.extr.service.PaperAssemblyService;
import com.extr.service.PaperAssemblyService.Context;

@RestController
@RequestMapping("/api/app/admin/paper-assembly")
public class PaperAssemblyController {
    private static final String KEY = PaperAssemblyController.class.getName();
    private final PaperAssemblyService service;
    public PaperAssemblyController(PaperAssemblyService service) { this.service = service; }

    @GetMapping("/categories")
    public Object categories() { return service.categories(); }

    @GetMapping("/stages")
    public Object stages() { return service.stages(); }

    @SuppressWarnings("unchecked")
    private LinkedHashMap<String, Context> contexts(HttpSession session) {
        var contexts = (LinkedHashMap<String, Context>) session.getAttribute(KEY);
        if (contexts == null) { contexts = new LinkedHashMap<>(); session.setAttribute(KEY, contexts); }
        contexts.values().removeIf(c -> System.currentTimeMillis() - c.created > PaperAssemblyService.TTL_MILLIS);
        return contexts;
    }
    private Context context(HttpSession session, String id, UserInfo user) {
        Context ctx = contexts(session).get(id);
        if (ctx == null || ctx.owner != user.getUserid())
            throw new ResponseStatusException(HttpStatus.GONE, "预览已过期或不属于当前会话，请重新生成");
        return ctx;
    }

    @PostMapping("/generate")
    public Preview generate(@RequestBody Config input, HttpSession session, @AuthenticationPrincipal UserInfo user) {
        synchronized (session) {
            var all = contexts(session);
            Context ctx = service.generate(input, user.getUserid());
            while (all.size() >= 2) all.remove(all.keySet().iterator().next());
            all.put(ctx.id, ctx);
            return service.preview(ctx);
        }
    }
    @GetMapping("/{id}/candidates")
    public Object candidates(@PathVariable String id, @RequestParam int questionId,
            @RequestParam(defaultValue="false") boolean differentScore, @RequestParam(defaultValue="") String search,
            @RequestParam(defaultValue="1") int page, HttpSession session, @AuthenticationPrincipal UserInfo user) {
        synchronized (session) { return service.candidates(context(session, id, user), questionId, differentScore, search, page); }
    }
    @PostMapping("/edit")
    public Preview edit(@RequestBody Edit input, HttpSession session, @AuthenticationPrincipal UserInfo user) {
        synchronized (session) { return service.edit(context(session, input.generationId(), user), input); }
    }
    @PostMapping("/save")
    public Object save(@RequestBody Save input, HttpSession session, @AuthenticationPrincipal UserInfo user) {
        synchronized (session) {
            Context ctx = context(session, input.generationId(), user);
            int id = service.save(ctx, input.revision(), input.ignoreRatioWarning());
            ctx.savedId = id; // Set only after the transactional service has committed successfully.
            return Map.of("result", "success", "generatedId", id);
        }
    }
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> badRequest(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(Map.of("result", "error", "messageInfo", error.getMessage()));
    }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> failure(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("result", "error", "messageInfo", Objects.toString(error.getReason(), "请求失败")));
    }
}
