package com.minicbs.minicbs.account.web;

import com.minicbs.minicbs.account.dto.AccountResponse;
import com.minicbs.minicbs.account.dto.ChangeAccountStatusRequest;
import com.minicbs.minicbs.account.dto.CreateAccountRequest;
import com.minicbs.minicbs.account.entity.AccountStatus;
import com.minicbs.minicbs.account.entity.AccountType;
import com.minicbs.minicbs.account.exception.AccountConflictException;
import com.minicbs.minicbs.account.service.AccountService;
import com.minicbs.minicbs.customer.exception.CustomerNotFoundException;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
public class AccountPageController {

    private final AccountService accountService;

    public AccountPageController(AccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping("/accounts/new")
    public String newAccountForm(Model model) {
        model.addAttribute("accountForm", new CreateAccountRequest());
        model.addAttribute("accountTypes", AccountType.values());
        return "accounts/new";
    }

    @PostMapping("/accounts")
    public String create(@Valid @ModelAttribute("accountForm") CreateAccountRequest request,
                         BindingResult bindingResult, Model model) {
        model.addAttribute("accountTypes", AccountType.values());
        if (bindingResult.hasErrors()) {
            return "accounts/new";
        }
        try {
            AccountResponse account = accountService.create(request.getCustomerId(), request.getType());
            return "redirect:/accounts/" + account.getId();
        } catch (AccountConflictException | CustomerNotFoundException exception) {
            model.addAttribute("formError", exception.getMessage());
            return "accounts/new";
        }
    }

    @GetMapping("/accounts/{id}")
    public String details(@PathVariable Long id, Model model) {
        addAccountDetails(id, model);
        return "accounts/details";
    }

    @PostMapping("/accounts/{id}/status")
    public String changeStatus(@PathVariable Long id,
                               @Valid @ModelAttribute("statusForm") ChangeAccountStatusRequest request,
                               BindingResult bindingResult, Model model) {
        addAccountDetails(id, model);
        if (bindingResult.hasErrors()) {
            return "accounts/details";
        }
        try {
            accountService.changeStatus(id, request.getStatus(), request.getVersion());
            return "redirect:/accounts/" + id;
        } catch (AccountConflictException exception) {
            model.addAttribute("conflict", true);
            model.addAttribute("statusError", exception.getMessage());
            addAccountDetails(id, model);
            return "accounts/details";
        }
    }

    private void addAccountDetails(Long id, Model model) {
        AccountResponse account = accountService.findById(id);
        model.addAttribute("account", account);
        model.addAttribute("statusForm", statusRequest(account));
        model.addAttribute("statuses", AccountStatus.values());
    }

    private ChangeAccountStatusRequest statusRequest(AccountResponse account) {
        ChangeAccountStatusRequest request = new ChangeAccountStatusRequest();
        request.setStatus(account.getStatus());
        request.setVersion(account.getVersion());
        return request;
    }
}
