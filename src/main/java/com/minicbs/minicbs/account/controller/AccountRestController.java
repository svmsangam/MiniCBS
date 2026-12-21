package com.minicbs.minicbs.account.controller;

import com.minicbs.minicbs.account.dto.AccountBalanceResponse;
import com.minicbs.minicbs.account.dto.AccountResponse;
import com.minicbs.minicbs.account.dto.ChangeAccountStatusRequest;
import com.minicbs.minicbs.account.dto.CreateAccountRequest;
import com.minicbs.minicbs.account.service.AccountService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/accounts")
public class AccountRestController {

    private final AccountService accountService;

    public AccountRestController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> create(@Valid @RequestBody CreateAccountRequest request) {
        AccountResponse account = accountService.create(request.getCustomerId(), request.getType());
        return ResponseEntity.created(URI.create("/api/accounts/" + account.getId())).body(account);
    }

    @GetMapping("/{id}")
    public AccountResponse findById(@PathVariable Long id) {
        return accountService.findById(id);
    }

    @GetMapping("/{id}/balance")
    public AccountBalanceResponse findBalance(@PathVariable Long id) {
        return accountService.findBalance(id);
    }

    @PutMapping("/{id}/status")
    public AccountResponse changeStatus(@PathVariable Long id,
                                        @Valid @RequestBody ChangeAccountStatusRequest request) {
        return accountService.changeStatus(id, request.getStatus(), request.getVersion());
    }
}
