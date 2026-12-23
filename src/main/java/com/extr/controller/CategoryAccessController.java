package com.extr.controller;

import com.extr.service.CategoryAccessService;
import com.extr.security.UserAccessPolicy;
import com.extr.security.UserInfo;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/app")
public class CategoryAccessController {
    private final CategoryAccessService service;
    private final UserAccessPolicy policy;
    public CategoryAccessController(CategoryAccessService service,UserAccessPolicy policy){this.service=service;this.policy=policy;}
    @GetMapping("/admin/category-access/fields") public Object fields(){return service.fields();}
    @GetMapping("/admin/users/{id}/category-access") public Object get(@PathVariable int id){policy.requireManageableUser(id);return service.access(id);}
    @PutMapping("/admin/users/{id}/category-access") public Object save(@PathVariable int id,@RequestBody CategoryAccessService.Selection value,@AuthenticationPrincipal UserInfo user){policy.requireManageableUser(id);return service.save(id,value,user.getUserid());}
    @GetMapping("/student/category-access") public Object mine(@AuthenticationPrincipal UserInfo user){var access=service.access(user.getUserid());return Map.of("access",access,"label",access.label(),"points",service.points(user));}
}
