package com.ChittyBankService.Client.View;

import java.util.function.Consumer;
import com.ChittyBankService.Client.TellerClient;
import com.ChittyBankService.Teller.TellerApi.Command;
import com.ChittyBankService.Teller.TellerApi.CustomerView;
import javafx.fxml.FXML;
import javafx.scene.control.TextField;

public class AddCustomerController extends TellerForm {
    private final Integer customerId;
    @FXML private TextField name, dni, openingInput;

    AddCustomerController(TellerClient api, int officeId, Integer customerId, Consumer<CustomerView> saved) {
        super(api, officeId, saved);
        this.customerId = customerId;
    }

    @FXML private void initialize() {
        if (customerId == null) {
            name.textProperty().addListener((prop, old, value) -> edited());
            dni.textProperty().addListener((prop, old, value) -> edited());
        }
        openingInput.textProperty().addListener((prop, old, value) -> edited());
    }

    @FXML private void save() {
        submit(() -> {
            Command command = command();
            command.amount = decimal(openingInput, "the opening deposit");
            CustomerView result;
            if (customerId == null) {
                command.name = name.getText().trim();
                command.dni = dni.getText().trim();
                result = api.register(command);
            } else {
                result = api.open(customerId, command);
            }
            saved.accept(result);
            close();
        });
    }
}
