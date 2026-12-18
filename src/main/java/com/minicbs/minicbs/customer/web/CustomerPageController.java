package com.minicbs.minicbs.customer.web;

import com.minicbs.minicbs.customer.dto.CreateCustomerRequest;
import com.minicbs.minicbs.customer.dto.CustomerResponse;
import com.minicbs.minicbs.customer.dto.UpdateCustomerRequest;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.exception.CustomerVersionConflictException;
import com.minicbs.minicbs.customer.service.CustomerService;
import jakarta.persistence.OptimisticLockException;
import jakarta.validation.Valid;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
public class CustomerPageController {

    private final CustomerService customerService;

    public CustomerPageController(CustomerService customerService) {
        this.customerService = customerService;
    }

    @GetMapping("/customers/new")
    public String newCustomerForm(Model model) {
        model.addAttribute("customerForm", new CreateCustomerRequest());
        return "customers/new";
    }

    @PostMapping("/customers")
    public String register(@Valid @ModelAttribute("customerForm") CreateCustomerRequest request,
                           BindingResult bindingResult) {
        if (bindingResult.hasErrors()) {
            return "customers/new";
        }
        CustomerResponse customer = customerService.register(request);
        return "redirect:/customers/" + customer.getId();
    }

    @GetMapping("/customers/{id}")
    public String details(@PathVariable Long id, Model model) {
        model.addAttribute("customer", customerService.findById(id));
        return "customers/details";
    }

    @GetMapping("/customers/{id}/edit")
    public String editForm(@PathVariable Long id, Model model) {
        CustomerResponse customer = customerService.findById(id);
        model.addAttribute("customer", customer);
        model.addAttribute("customerId", id);
        model.addAttribute("customerForm", updateRequest(customer));
        model.addAttribute("statuses", CustomerStatus.values());
        return "customers/edit";
    }

    @PostMapping("/customers/{id}")
    public String update(@PathVariable Long id,
                         @Valid @ModelAttribute("customerForm") UpdateCustomerRequest request,
                         BindingResult bindingResult, Model model) {
        model.addAttribute("customerId", id);
        model.addAttribute("customer", customerService.findById(id));
        model.addAttribute("statuses", CustomerStatus.values());
        if (bindingResult.hasErrors()) {
            return "customers/edit";
        }
        try {
            customerService.update(id, request);
            return "redirect:/customers/" + id;
        } catch (CustomerVersionConflictException | OptimisticLockingFailureException | OptimisticLockException conflict) {
            model.addAttribute("conflict", true);
            CustomerResponse current = customerService.findById(id);
            model.addAttribute("currentCustomer", current);
            model.addAttribute("customer", current);
            return "customers/edit";
        }
    }

    private UpdateCustomerRequest updateRequest(CustomerResponse customer) {
        UpdateCustomerRequest request = new UpdateCustomerRequest();
        request.setFirstName(customer.getFirstName());
        request.setMiddleName(customer.getMiddleName());
        request.setLastName(customer.getLastName());
        request.setAddress(customer.getAddress());
        request.setEmail(customer.getEmail());
        request.setPhoneNumber(customer.getPhoneNumber());
        request.setStatus(customer.getStatus());
        request.setVersion(customer.getVersion());
        return request;
    }
}
