package com.minicbs.minicbs.transaction.controller;

import com.minicbs.minicbs.transaction.dto.FinancialTransactionHistoryResponse;
import com.minicbs.minicbs.transaction.service.FinancialTransactionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/accounts/{accountId}/transactions")
public class AccountTransactionRestController {

    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_PAGE_SIZE = 20;

    private final FinancialTransactionService transactionService;

    public AccountTransactionRestController(FinancialTransactionService transactionService) {
        this.transactionService = transactionService;
    }

    @GetMapping
    public FinancialTransactionHistoryResponse findAccountHistory(
            @PathVariable Long accountId,
            @RequestParam(defaultValue = "" + DEFAULT_PAGE) int page,
            @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
        return transactionService.findAccountHistory(accountId, page, size);
    }
}
