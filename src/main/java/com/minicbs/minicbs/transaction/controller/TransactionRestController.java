package com.minicbs.minicbs.transaction.controller;

import com.minicbs.minicbs.transaction.dto.DepositRequest;
import com.minicbs.minicbs.transaction.dto.FinancialTransactionResponse;
import com.minicbs.minicbs.transaction.dto.TransferRequest;
import com.minicbs.minicbs.transaction.dto.WithdrawalRequest;
import com.minicbs.minicbs.transaction.service.FinancialTransactionService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/transactions")
public class TransactionRestController {

    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    private final FinancialTransactionService transactionService;

    public TransactionRestController(FinancialTransactionService transactionService) {
        this.transactionService = transactionService;
    }

    @GetMapping("/{id}")
    public FinancialTransactionResponse findById(@PathVariable Long id) {
        return transactionService.findById(id);
    }

    @PostMapping("/{id}/reversals")
    public ResponseEntity<FinancialTransactionResponse> reverse(@PathVariable Long id) {
        FinancialTransactionResponse transaction = transactionService.reverse(id);
        return ResponseEntity.created(URI.create("/api/transactions/" + transaction.getId()))
                .body(transaction);
    }

    @PostMapping("/deposits")
    public ResponseEntity<FinancialTransactionResponse> deposit(
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody DepositRequest request) {
        FinancialTransactionResponse transaction = transactionService.deposit(
                idempotencyKey, request.getAccountId(), request.getAmount());
        return ResponseEntity.created(URI.create("/api/transactions/" + transaction.getId()))
                .body(transaction);
    }

    @PostMapping("/withdrawals")
    public ResponseEntity<FinancialTransactionResponse> withdraw(
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody WithdrawalRequest request) {
        FinancialTransactionResponse transaction = transactionService.withdraw(
                idempotencyKey, request.getAccountId(), request.getAmount());
        return ResponseEntity.created(URI.create("/api/transactions/" + transaction.getId()))
                .body(transaction);
    }

    @PostMapping("/transfers")
    public ResponseEntity<FinancialTransactionResponse> transfer(
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        FinancialTransactionResponse transaction = transactionService.transfer(
                idempotencyKey, request.getSourceAccountId(), request.getDestinationAccountId(),
                request.getAmount());
        return ResponseEntity.created(URI.create("/api/transactions/" + transaction.getId()))
                .body(transaction);
    }
}
