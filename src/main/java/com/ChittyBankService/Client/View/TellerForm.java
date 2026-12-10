package com.ChittyBankService.Client.View;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.web.client.RestClientException;

import com.ChittyBankService.Client.TellerClient;
import com.ChittyBankService.Teller.TellerApi.Command;
import com.ChittyBankService.Teller.TellerApi.CustomerView;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

public abstract class TellerForm {
    final TellerClient api;
    final int officeId;
    final Consumer<CustomerView> saved;
    @FXML protected Label feedback;
    private String requestId;

    TellerForm(TellerClient api, int officeId, Consumer<CustomerView> saved) {
        this.api = api;
        this.officeId = officeId;
        this.saved = saved;
    }

    final Command command() {
        Command command = new Command();
        command.officeId = officeId;
        if (requestId == null) requestId = UUID.randomUUID().toString();
        command.requestId = requestId;
        return command;
    }

    void edited() {
        requestId = null;
        feedback.setText("");
    }

    final BigDecimal decimal(TextField field, String label) {
        String value = field.getText().trim();
        if (!value.matches("(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")) {
            throw new IllegalArgumentException("Enter a positive number for " + label + ".");
        }
        return new BigDecimal(value);
    }

    final void submit(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException error) {
            feedback.setText(error.getMessage());
        } catch (RestClientException error) {
            feedback.setText(api.error(error));
        }
    }

    @FXML protected final void close() {
        feedback.getScene().getWindow().hide();
    }
}
