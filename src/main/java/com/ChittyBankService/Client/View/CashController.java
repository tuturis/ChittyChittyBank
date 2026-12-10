package com.ChittyBankService.Client.View;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import com.ChittyBankService.Client.TellerClient;
import com.ChittyBankService.Teller.TellerApi.Command;
import com.ChittyBankService.Teller.TellerApi.CustomerView;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;

public class CashController extends AccountForm {
    private final String action;
    @FXML private TextField amountInput;
    @FXML private Button submitButton;

    CashController(TellerClient api, int officeId, CustomerView customer, int accountId,
                   Consumer<CustomerView> saved, IntConsumer selectAccount, String action) {
        super(api, officeId, customer, accountId, saved, selectAccount);
        this.action = action;
    }

    @FXML private void initialize() {
        initializeAccounts();
        submitButton.setText(action);
        submitButton.disableProperty().bind(amountInput.textProperty().isEmpty().or(accountCombo.valueProperty().isNull()));
        amountInput.textProperty().addListener((prop, old, value) -> edited());
    }

    @FXML private void post() {
        submit(() -> {
            Command command = command();
            command.direction = action.toUpperCase(Locale.ROOT);
            command.amount = decimal(amountInput, "the amount");
            confirmed(api.cash(customerId, accountId(), command));
            amountInput.clear();
            feedback.setText(action.equals("Deposit") ? "Deposit confirmed." : "Withdrawal confirmed.");
        });
    }
}
