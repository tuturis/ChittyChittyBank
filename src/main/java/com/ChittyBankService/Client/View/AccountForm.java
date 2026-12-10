package com.ChittyBankService.Client.View;

import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import com.ChittyBankService.Client.Main;
import com.ChittyBankService.Client.TellerClient;
import com.ChittyBankService.Teller.TellerApi.AccountView;
import com.ChittyBankService.Teller.TellerApi.CustomerView;
import javafx.fxml.FXML;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;

/** Cash and exchange dialogs work with one of this customer's EUR accounts. */
public abstract class AccountForm extends TellerForm {
    final int customerId;
    private final CustomerView initialCustomer;
    private final int initialAccountId;
    private final IntConsumer selectAccount;
    @FXML protected ComboBox<AccountView> accountCombo;
    @FXML protected Label balanceLabel;

    AccountForm(TellerClient api, int officeId, CustomerView customer, int accountId,
                Consumer<CustomerView> saved, IntConsumer selectAccount) {
        super(api, officeId, saved);
        customerId = customer.id;
        initialCustomer = customer;
        initialAccountId = accountId;
        this.selectAccount = selectAccount;
    }

    final void initializeAccounts() {
        accountCombo.setConverter(Main.label(a -> a.id + " " + a.currency));
        accountCombo.valueProperty().addListener((prop, old, selected) -> {
            edited();
            if (selected != null) selectAccount.accept(selected.id);
            balanceLabel.setText(selected == null ? "" : selected.balance.setScale(2, RoundingMode.HALF_UP).toPlainString());
        });
        showAccounts(initialCustomer, initialAccountId);
    }

    final int accountId() {
        return accountCombo.getValue().id;
    }

    final void confirmed(CustomerView result) {
        int selected = accountId();
        saved.accept(result);
        showAccounts(result, selected);
    }

    private void showAccounts(CustomerView customer, int selectedId) {
        List<AccountView> eur = customer.accounts.stream().filter(a -> "EUR".equals(a.currency))
                .sorted(Comparator.comparing(a -> a.id)).collect(Collectors.toList());
        accountCombo.getItems().setAll(eur);
        eur.stream().filter(a -> a.id == selectedId).findFirst().ifPresent(accountCombo::setValue);
    }
}
