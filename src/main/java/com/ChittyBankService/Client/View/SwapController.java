package com.ChittyBankService.Client.View;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import com.ChittyBankService.Client.TellerClient;
import com.ChittyBankService.Teller.TellerApi.Command;
import com.ChittyBankService.Teller.TellerApi.CustomerView;
import com.ChittyBankService.Teller.TellerApi.Quote;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

public class SwapController extends AccountForm {
    private final List<String> currencies;
    private Quote quote;
    @FXML private ComboBox<String> directionCombo, currencyCombo;
    @FXML private TextField quantityInput;
    @FXML private Label rateLabel, feeLabel, totalCaption, totalLabel;
    @FXML private Button quoteButton, confirmButton;

    SwapController(TellerClient api, int officeId, CustomerView customer, int accountId,
                   Consumer<CustomerView> saved, IntConsumer selectAccount, List<String> currencies) {
        super(api, officeId, customer, accountId, saved, selectAccount);
        this.currencies = currencies;
    }

    @FXML private void initialize() {
        initializeAccounts();
        directionCombo.getItems().setAll("Buy", "Sell");
        directionCombo.getSelectionModel().selectFirst();
        currencyCombo.getItems().setAll(currencies);
        currencyCombo.getSelectionModel().selectFirst();
        directionCombo.valueProperty().addListener((prop, old, value) -> edited());
        currencyCombo.valueProperty().addListener((prop, old, value) -> edited());
        quantityInput.textProperty().addListener((prop, old, value) -> edited());
        quoteButton.disableProperty().bind(quantityInput.textProperty().isEmpty()
                .or(currencyCombo.valueProperty().isNull()).or(accountCombo.valueProperty().isNull()));
        if (currencies.isEmpty()) feedback.setText("This office has no foreign currencies available.");
    }

    @Override void edited() {
        super.edited();
        quote = null;
        rateLabel.setText("");
        feeLabel.setText("");
        totalLabel.setText("");
        totalCaption.setText("Sell".equals(directionCombo.getValue()) ? "EUR credit" : "EUR debit");
        confirmButton.setDisable(true);
    }

    private Command exchangeDetails() {
        Command command = command();
        command.currency = currencyCombo.getValue();
        command.direction = directionCombo.getValue().toUpperCase(Locale.ROOT);
        command.quantity = decimal(quantityInput, "the foreign quantity");
        return command;
    }

    @FXML private void getQuote() {
        submit(() -> {
            Command command = exchangeDetails();
            Quote fresh = api.quote(customerId, accountId(), command);
            if (quote != null && (fresh.rate.compareTo(quote.rate) != 0
                    || fresh.feePercent.compareTo(quote.feePercent) != 0)) edited();
            quote = fresh;
            rateLabel.setText(quote.rate.toPlainString() + " EUR per " + command.currency);
            feeLabel.setText(quote.fee.toPlainString() + " EUR (" + quote.feePercent.stripTrailingZeros().toPlainString() + "%)");
            totalLabel.setText(quote.total.toPlainString());
            feedback.setText("");
            confirmButton.setDisable(false);
        });
    }

    @FXML private void settle() {
        if (quote == null) return;
        submit(() -> {
            Command command = exchangeDetails();
            command.quotedRate = quote.rate;
            command.quotedFeePercent = quote.feePercent;
            confirmed(api.exchange(customerId, accountId(), command));
            quantityInput.clear();
            feedback.setText("BUY".equals(command.direction) ? "Purchase confirmed." : "Sale confirmed.");
        });
    }
}
