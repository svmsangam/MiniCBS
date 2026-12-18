package com.minicbs.minicbs.customer.controller;

import com.minicbs.minicbs.customer.dto.CreateCustomerRequest;
import com.minicbs.minicbs.customer.dto.CustomerResponse;
import com.minicbs.minicbs.customer.dto.UpdateCustomerRequest;
import com.minicbs.minicbs.customer.service.CustomerService;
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
@RequestMapping("/api/customers")
public class CustomerRestController {
    private final CustomerService customerService;
    public CustomerRestController(CustomerService customerService) { this.customerService = customerService; }

    @PostMapping
    public ResponseEntity<CustomerResponse> register(@Valid @RequestBody CreateCustomerRequest request) {
        CustomerResponse customer = customerService.register(request);
        return ResponseEntity.created(URI.create("/api/customers/" + customer.getId())).body(customer);
    }

    @GetMapping("/{id}")
    public CustomerResponse findById(@PathVariable Long id) { return customerService.findById(id); }

    @PutMapping("/{id}")
    public CustomerResponse update(@PathVariable Long id, @Valid @RequestBody UpdateCustomerRequest request) {
        return customerService.update(id, request);
    }
}
