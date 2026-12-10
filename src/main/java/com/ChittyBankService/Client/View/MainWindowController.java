package com.ChittyBankService.Client.View;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import org.springframework.web.client.RestClientException;

import com.ChittyBankService.Client.Main;
import com.ChittyBankService.Client.TellerClient;
import com.ChittyBankService.Teller.TellerApi.CustomerView;
import com.ChittyBankService.Teller.TellerApi.TransactionView;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;

public class MainWindowController {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private final Main app;
    private final TellerClient api;
    private final int officeId;
    private CustomerView customer;
    private Integer accountId;
    @FXML private TextField dniInput;
    @FXML private Label status;
    @FXML private Button depositbtn, withdrawbtn, swapbtn, accountbtn;
    @FXML private Label historyTitle;
    @FXML private TableView<TransactionView> transactionHistory;
    @FXML private TableColumn<TransactionView, String> dateColumn, accountColumn, descriptionColumn, amountColumn;

    public MainWindowController(Main app, TellerClient api, int officeId) {
        this.app = app;
        this.api = api;
        this.officeId = officeId;
    }

    @FXML private void initialize() {
        historyTitle.visibleProperty().bind(transactionHistory.visibleProperty());
        dateColumn.setCellValueFactory(row -> {
            Long timestamp = row.getValue().timestamp;
            return new ReadOnlyStringWrapper(timestamp == null ? "" : DATE_TIME.format(Instant.ofEpochMilli(timestamp)));
        });
        accountColumn.setCellValueFactory(row -> new ReadOnlyStringWrapper(row.getValue().accountId.toString()));
        descriptionColumn.setCellValueFactory(row -> new ReadOnlyStringWrapper(row.getValue().details));
        descriptionColumn.setCellFactory(column -> new TableCell<TransactionView, String>() {
            private final Tooltip fullDescription = new Tooltip();

            @Override
            protected void updateItem(String description, boolean empty) {
                super.updateItem(description, empty);
                setText(empty ? null : description);
                fullDescription.setText(getText());
                setTooltip(empty || description == null ? null : fullDescription);
            }
        });
        amountColumn.setCellValueFactory(row -> {
            TransactionView posting = row.getValue();
            BigDecimal amount = posting.amount;
            String sign = amount.signum() > 0 ? "+" : "";
            return new ReadOnlyStringWrapper(sign + amount.setScale(2).toPlainString() + " " + posting.currency);
        });
        transactionHistory.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        clearSelection();
        dniInput.textProperty().addListener((prop, old, value) -> clearSelection());
    }

    private void clearSelection() {
        customer = null;
        accountId = null;
        transactionHistory.getItems().clear();
        transactionHistory.setVisible(false);
        status.setText("");
        accountbtn.setDisable(true);
        setCashDisabled(true);
    }

    private void setCashDisabled(boolean disabled) {
        depositbtn.setDisable(disabled);
        withdrawbtn.setDisable(disabled);
        swapbtn.setDisable(disabled);
    }

    private void select(CustomerView saved) {
        dniInput.setText(saved.dni);
        customer = saved;
        transactionHistory.getItems().setAll(saved.transactions);
        transactionHistory.setVisible(true);
        if (!saved.transactions.isEmpty()) transactionHistory.scrollTo(0);
        if (saved.accounts.stream().noneMatch(a -> Objects.equals(a.id, accountId) && "EUR".equals(a.currency))) {
            accountId = saved.accounts.stream().filter(a -> "EUR".equals(a.currency))
                    .map(a -> a.id).min(Integer::compare).orElse(null);
        }
        accountbtn.setDisable(false);
        setCashDisabled(accountId == null);
        status.setText(saved.name + "   ·   DNI " + saved.dni);
    }

    @FXML private void findCustomerBtn() {
        String dni = dniInput.getText().trim();
        clearSelection();
        if (dni.isEmpty()) {
            status.setText("Enter a DNI.");
            return;
        }
        try {
            select(api.find(dni));
        } catch (RestClientException error) {
            status.setText(api.error(error));
        }
    }

    @FXML private void addCustomer() throws IOException {
        AddCustomerController form = new AddCustomerController(api, officeId, null, saved -> {
            select(saved);
            status.setText("Registered " + saved.name + " with a EUR account.");
        });
        app.dialog("AddCustomer.fxml", "Register customer", form, "name");
    }

    @FXML private void accountBtn() throws IOException {
        AddCustomerController form = new AddCustomerController(api, officeId, customer.id, saved -> {
            select(saved);
            status.setText("Opened a EUR account for " + saved.name + ".");
        });
        app.dialog("AddNewAccount.fxml", "Open account", form, "openingInput");
    }

    @FXML private void depositBtn() throws IOException { showCash("Deposit"); }
    @FXML private void withdrawBtn() throws IOException { showCash("Withdraw"); }

    private void showCash(String action) throws IOException {
        if (!reloadSelected()) return;
        CashController form = new CashController(api, officeId, customer, accountId, this::select,
                selected -> accountId = selected, action);
        app.dialog("Deposit.fxml", action, form, "accountCombo");
    }

    @FXML private void swapBtn() throws IOException {
        if (!reloadSelected()) return;
        try {
            SwapController form = new SwapController(api, officeId, customer, accountId, this::select,
                    selected -> accountId = selected, api.currencies(officeId));
            app.dialog("Swap.fxml", "Exchange foreign cash", form, "accountCombo");
        } catch (RestClientException error) {
            status.setText(api.error(error));
        }
    }

    private boolean reloadSelected() {
        int selectedId = customer.id;
        try {
            CustomerView found = api.find(customer.dni);
            if (found.id != selectedId) {
                clearSelection();
                status.setText("The selected customer changed. Find the DNI again.");
                return false;
            }
            select(found);
            return accountId != null;
        } catch (RestClientException error) {
            clearSelection();
            status.setText(api.error(error));
            return false;
        }
    }
}
