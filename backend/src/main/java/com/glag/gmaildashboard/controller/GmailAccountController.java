package com.glag.gmaildashboard.controller;

import com.glag.gmaildashboard.dto.GmailAccountDto;
import com.glag.gmaildashboard.service.GmailAccountService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/accounts")
public class GmailAccountController {
    private final GmailAccountService accountService;

    public GmailAccountController(GmailAccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping
    public List<GmailAccountDto> accounts() {
        return accountService.getAccounts();
    }

    /** Account ids from top to bottom of the dashboard. */
    @PostMapping("/order")
    public ResponseEntity<Void> saveOrder(@RequestBody List<Long> ids) {
        accountService.saveOrder(ids);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        accountService.deleteAccount(id);
        return ResponseEntity.noContent().build();
    }
}
