package com.ChittyBankService.Client.View;

import java.io.IOException;
import com.ChittyBankService.Client.Main;
import com.ChittyBankService.Client.TellerClient;
import com.ChittyBankService.Model.Branch;
import com.ChittyBankService.Model.Employee;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;

public class LoginController {
    private final Main app;
    private final TellerClient api;
    @FXML private ComboBox<Branch> branchCombo;
    @FXML private ComboBox<Employee> employeeCombo;
    @FXML private Button enter;

    public LoginController(Main app, TellerClient api) {
        this.app = app;
        this.api = api;
    }

    @FXML private void initialize() {
        branchCombo.setConverter(Main.label(Branch::getName));
        employeeCombo.setConverter(Main.label(Employee::getName));
        enter.disableProperty().bind(employeeCombo.valueProperty().isNull());
        branchCombo.valueProperty().addListener((prop, old, selected) -> showEmployees(selected));
        branchCombo.getItems().setAll(api.bank().getBranches());
        branchCombo.getSelectionModel().selectFirst();
    }

    private void showEmployees(Branch office) {
        employeeCombo.getItems().clear();
        if (office != null) {
            employeeCombo.getItems().setAll(office.getEmployees());
            employeeCombo.getSelectionModel().selectFirst();
        }
    }

    @FXML private void login() throws IOException {
        app.showView("MainView.fxml", new MainWindowController(app, api, branchCombo.getValue().getId()));
    }
}
