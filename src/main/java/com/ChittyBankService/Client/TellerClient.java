package com.ChittyBankService.Client;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLEncoder;
import java.util.Arrays;
import java.util.List;

import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import com.ChittyBankService.Model.Bank;
import com.ChittyBankService.Teller.TellerApi.Command;
import com.ChittyBankService.Teller.TellerApi.CustomerView;
import com.ChittyBankService.Teller.TellerApi.Quote;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class TellerClient {
    private final String base = System.getenv().getOrDefault("CHITTY_BANK_SERVER_URL", "http://localhost:8080")
            .replaceFirst("/+$", "");
    private final RestTemplate api = new RestTemplateBuilder().rootUri(base)
            .setConnectTimeout(5000).setReadTimeout(10000).build();
    private final ObjectMapper json = new ObjectMapper();

    public Bank bank() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return api.postForObject("/bank", new HttpEntity<Void>(headers), Bank.class);
    }

    public CustomerView find(String dni) {
        try {
            URI uri = URI.create(base + "/teller/customers?dni=" + URLEncoder.encode(dni, "UTF-8"));
            return api.getForObject(uri, CustomerView.class);
        } catch (UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public List<String> currencies(int officeId) {
        return Arrays.asList(api.getForObject("/teller/offices/{office}/currencies", String[].class, officeId));
    }

    public CustomerView register(Command command) {
        return api.postForObject("/teller/customers", command, CustomerView.class);
    }

    public CustomerView open(int customerId, Command command) {
        return api.postForObject("/teller/customers/{customer}/accounts", command, CustomerView.class, customerId);
    }

    public CustomerView cash(int customerId, int accountId, Command command) {
        return api.postForObject(account(customerId, accountId) + "/cash", command, CustomerView.class);
    }

    public Quote quote(int customerId, int accountId, Command command) {
        return api.postForObject(account(customerId, accountId) + "/exchange/quote", command, Quote.class);
    }

    public CustomerView exchange(int customerId, int accountId, Command command) {
        return api.postForObject(account(customerId, accountId) + "/exchange", command, CustomerView.class);
    }

    private String account(int customerId, int accountId) {
        return "/teller/customers/" + customerId + "/accounts/" + accountId;
    }

    public String error(RestClientException error) {
        if (error instanceof HttpStatusCodeException) {
            HttpStatusCodeException response = (HttpStatusCodeException) error;
            try {
                JsonNode body = json.readTree(response.getResponseBodyAsString());
                if (body != null && body.hasNonNull("message")) return body.get("message").asText();
            } catch (IOException ignored) {
                // A proxy can return an HTML error page.
            }
            return "The server returned HTTP " + response.getRawStatusCode() + ".";
        }
        return "Could not confirm the response. Check the connection and retry with the same details.";
    }
}
