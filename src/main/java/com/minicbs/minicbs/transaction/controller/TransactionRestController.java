package com.minicbs.minicbs.transaction.controller;

import com.minicbs.minicbs.transaction.dto.DepositRequest;
import com.minicbs.minicbs.transaction.dto.FinancialTransactionResponse;
import com.minicbs.minicbs.transaction.dto.TransferRequest;
import com.minicbs.minicbs.transaction.dto.WithdrawalRequest;
import com.minicbs.minicbs.transaction.service.FinancialTransactionService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/transactions")
public class TransactionRestController {

    private final FinancialTransactionService transactionService;

    public TransactionRestController(FinancialTransactionService transactionService) {
        this.transactionService = transactionService;
    }

    @PostMapping("/deposits")
    public ResponseEntity<FinancialTransactionResponse> deposit(@Valid @RequestBody DepositRequest request) {
        FinancialTransactionResponse transaction = transactionService.deposit(
                request.getAccountId(), request.getAmount());
        return ResponseEntity.created(URI.create("/api/transactions/" + transaction.getId()))
                .body(transaction);
    }

    @PostMapping("/withdrawals")
    public ResponseEntity<FinancialTransactionResponse> withdraw(@Valid @RequestBody WithdrawalRequest request) {
        FinancialTransactionResponse transaction = transactionService.withdraw(
                request.getAccountId(), request.getAmount());
        return ResponseEntity.created(URI.create("/api/transactions/" + transaction.getId()))
                .body(transaction);
    }

    @PostMapping("/transfers")
    public ResponseEntity<FinancialTransactionResponse> transfer(@Valid @RequestBody TransferRequest request) {
        FinancialTransactionResponse transaction = transactionService.transfer(
                request.getSourceAccountId(), request.getDestinationAccountId(), request.getAmount());
        return ResponseEntity.created(URI.create("/api/transactions/" + transaction.getId()))
                .body(transaction);
    }
}
