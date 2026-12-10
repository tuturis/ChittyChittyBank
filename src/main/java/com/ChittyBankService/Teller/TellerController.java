package com.ChittyBankService.Teller;

import com.ChittyBankService.Teller.TellerApi.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/teller")
public class TellerController {
    private final TellerService service;

    public TellerController(TellerService service) {
        this.service = service;
    }

    @GetMapping("/customers")
    public CustomerView find(@RequestParam String dni) {
        return service.find(dni);
    }

    @PostMapping("/customers")
    public CustomerView register(@RequestBody Command command) {
        return service.register(command);
    }

    @PostMapping("/customers/{id}/accounts")
    public CustomerView open(@PathVariable int id, @RequestBody Command command) {
        return service.open(id, command);
    }

    @PostMapping("/customers/{id}/accounts/{accountId}/cash")
    public CustomerView cash(@PathVariable int id, @PathVariable int accountId, @RequestBody Command command) {
        return service.cash(id, accountId, command);
    }

    @GetMapping("/offices/{id}/currencies")
    public List<String> currencies(@PathVariable int id) {
        return service.currencies(id);
    }

    @PostMapping("/customers/{id}/accounts/{accountId}/exchange/quote")
    public Quote quote(@PathVariable int id, @PathVariable int accountId, @RequestBody Command command) {
        return service.quote(id, accountId, command);
    }

    @PostMapping("/customers/{id}/accounts/{accountId}/exchange")
    public CustomerView exchange(@PathVariable int id, @PathVariable int accountId, @RequestBody Command command) {
        return service.exchange(id, accountId, command);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> rejected(ResponseStatusException error) {
        return message(error.getStatus(), error.getReason());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> malformed() {
        return message(HttpStatus.BAD_REQUEST, "Check the amount and other values in the request.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> conflict() {
        return message(HttpStatus.CONFLICT, "That DNI or request ID is already in use.");
    }

    private ResponseEntity<Map<String, String>> message(HttpStatus status, String reason) {
        return ResponseEntity.status(status).body(Collections.singletonMap("message", reason));
    }
}
