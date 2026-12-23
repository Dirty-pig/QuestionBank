package com.extr.controller;

import com.extr.service.DepartmentService;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/app/admin")
public class DepartmentController {
    private final DepartmentService departments;
    public DepartmentController(DepartmentService departments) { this.departments = departments; }

    public record NameInput(String name) {}
    public record Assignment(String department) {}

    @GetMapping("/departments")
    public Object list() { return Map.of("items", departments.list()); }

    @PostMapping("/departments")
    public Object create(@RequestBody NameInput input) {
        departments.create(input.name());
        return Map.of("result", "success", "messageInfo", "部门已添加");
    }

    @DeleteMapping("/departments/{id}")
    public Object delete(@PathVariable int id) {
        departments.delete(id);
        return Map.of("result", "success", "messageInfo", "部门已删除");
    }

    @PutMapping("/users/{userId}/department")
    public Object assign(@PathVariable int userId, @RequestBody Assignment input) {
        departments.assign(userId, input.department());
        return Map.of("result", "success", "messageInfo", "成员部门已更新");
    }
}
