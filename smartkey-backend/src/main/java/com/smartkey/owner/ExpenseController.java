package com.smartkey.owner;

import java.sql.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/expenses")
public class ExpenseController {

    private final ExpenseService expenses;

    public ExpenseController(ExpenseService expenses) {
        this.expenses = expenses;
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam Date from, @RequestParam Date to,
                                          @RequestParam(required = false) UUID cabinId,
                                          @AuthenticationPrincipal Jwt jwt) {
        return expenses.list(ownerId(jwt), cabinId, from, to);
    }

    @PostMapping
    public Map<String, Object> create(@Valid @RequestBody ExpenseRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        return expenses.create(ownerId(jwt), request);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        expenses.delete(ownerId(jwt), id);
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
