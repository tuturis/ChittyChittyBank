import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.Window;

/** Exercises the packaged JavaFX screens, including their real FXML action handlers. */
public class ClientSmoke {
    private static final String DNI = "fx-" + UUID.randomUUID();
    private static final List<String> failures = new ArrayList<>();
    private static Scene desk;

    public static void premain(String args) {
        Thread startup = new Thread(() -> {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (System.nanoTime() < deadline) {
                try {
                    Platform.runLater(ClientSmoke::start);
                    return;
                } catch (IllegalStateException toolkitStarting) {
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException interrupted) {
                        return;
                    }
                }
            }
        });
        startup.setDaemon(true);
        startup.start();
    }

    @SuppressWarnings("deprecation")  // JavaFX 8's public window iterator.
    private static Scene showingScene(boolean modal) {
        Iterator<Window> windows = Window.impl_getWindows();
        while (windows.hasNext()) {
            Window window = windows.next();
            if (window.isShowing() && (modal ? window.getScene() != desk : window.getScene() == desk || desk == null)) {
                return window.getScene();
            }
        }
        return null;
    }

    private static void start() {
        try {
            desk = showingScene(false);
            if (desk == null || desk.lookup("#enter") == null) {
                javafx.animation.PauseTransition retry =
                        new javafx.animation.PauseTransition(javafx.util.Duration.millis(100));
                retry.setOnFinished(event -> Platform.runLater(ClientSmoke::start));
                retry.play();
                return;
            }
            select(control(desk, "branchCombo"), "Oil platform-Kiosk");
            select(control(desk, "employeeCombo"), "LaRevar");
            fire(desk, "enter");
            desk.getRoot().applyCss();
            check("seeded customer", () -> {
                find("234");
                dialog("depositbtn", d -> {
                    ComboBox<?> account = control(d, "accountCombo");
                    require(selectedLabel(account).endsWith(" EUR"), "Expected the seeded EUR account");
                    balance(d, "9000.00");
                });
            });
            check("edit and missing DNI clear selection", () -> {
                text(desk, "dniInput", "missing");
                allActionsDisabled();
                fire(desk, "findcustomerbtn");
                allActionsDisabled();
            });
            check("atomic registration and immediate selection", ClientSmoke::register);
            check("additional EUR account", () -> {
                selectFixture();
                dialog("accountbtn", d -> {
                    text(d, "openingInput", "1000.00");
                    fire(d, "submitButton");
                    require(!d.getWindow().isShowing(), "Account form stayed open after success");
                });
                selectFixture();
                dialog("depositbtn", d -> {
                    ComboBox<?> accounts = control(d, "accountCombo");
                    require(accounts.getItems().size() == 2, "Expected two persisted accounts");
                    accounts.getSelectionModel().select(1);
                    balance(d, "1000.00");
                });
            });
            check("retain selected account across dialogs", ClientSmoke::retainSelectedAccount);
            check("deposit then reload", () -> cash("depositbtn", "12.34", "1012.34"));
            check("withdraw then reload", () -> cash("withdrawbtn", "2.34", "1010.00"));
            check("overdraft rejection", () -> {
                selectFixture();
                dialog("withdrawbtn", d -> {
                    text(d, "amountInput", "9999999");
                    fire(d, "submitButton");
                    require(!((Label) control(d, "feedback")).getText().isEmpty(), "Missing refusal reason");
                    require("9999999".equals(((TextField) control(d, "amountInput")).getText()), "Lost rejected input");
                    balance(d, "1010.00");
                });
            });
            check("buy physical GBP", () -> exchange("Buy", "8.89", "1001.11"));
            check("sell physical GBP", () -> exchange("Sell", "8.71", "1009.82"));
            check("scrollable transaction history follows the customer and confirmed postings", ClientSmoke::transactionHistory);
            if (!failures.isEmpty()) throw new AssertionError("Failed desktop scenarios: " + failures);
            System.out.println("Desktop smoke passed: LaRevar / DNI 234 / EUR 9000; fresh customer "
                    + DNI + " / two EUR accounts / cash and GBP buy + sell / EUR 1009.82");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void register() {
        dialog("addcustomerbtn", d -> {
            text(d, "name", "Desktop teller test");
            text(d, "dni", DNI);
            text(d, "openingInput", "999.99");
            fire(d, "submitButton");
            require(d.getWindow().isShowing(), "Accepted too small an opening deposit");
            require(!((Label) control(d, "feedback")).getText().isEmpty(), "Missing validation reason");
            text(d, "openingInput", "1000");
            fire(d, "submitButton");
            require(!d.getWindow().isShowing(), "Registration stayed open after success");
        });
        require(DNI.equals(((TextField) control(desk, "dniInput")).getText()), "Created DNI was not selected");
        dialog("depositbtn", d -> balance(d, "1000"));
        selectFixture();
    }

    private static void cash(String button, String amount, String expected) {
        selectFixture();
        dialog(button, d -> {
            text(d, "amountInput", amount);
            fire(d, "submitButton");
            balance(d, expected);
            require(((TextField) control(d, "amountInput")).getText().isEmpty(), "Successful amount still submittable");
        });
        reloadBalance(expected);
    }

    private static void retainSelectedAccount() {
        selectFixture();
        dialog("depositbtn", d -> {
            ComboBox<?> accounts = control(d, "accountCombo");
            accounts.getSelectionModel().select(1);
            text(d, "amountInput", "0.01");
            fire(d, "submitButton");
            balance(d, "1000.01");
        });
        dialog("withdrawbtn", d -> {
            ComboBox<?> accounts = control(d, "accountCombo");
            require(accounts.getSelectionModel().getSelectedIndex() == 1, "Withdraw reset to the first account");
            balance(d, "1000.01");
            text(d, "amountInput", "0.01");
            fire(d, "submitButton");
            balance(d, "1000.00");
            accounts.getSelectionModel().selectFirst();
        });
        dialog("swapbtn", d -> {
            ComboBox<?> accounts = control(d, "accountCombo");
            require(accounts.getSelectionModel().getSelectedIndex() == 0, "Exchange lost the account selection");
            balance(d, "1000.00");
        });
    }

    private static void exchange(String direction, String expectedTotal, String expectedBalance) {
        selectFixture();
        dialog("swapbtn", d -> {
            select(control(d, "directionCombo"), direction);
            select(control(d, "currencyCombo"), "GBP");
            text(d, "quantityInput", "10");
            fire(d, "quoteButton");
            money(((Label) control(d, "totalLabel")).getText(), expectedTotal);
            fire(d, "confirmButton");
            balance(d, expectedBalance);
            require(((Button) control(d, "confirmButton")).isDisabled(), "Settled quote still submittable");
        });
        reloadBalance(expectedBalance);
    }

    private static void selectFixture() {
        find(DNI);
        require(!((Button) control(desk, "depositbtn")).isDisabled(), "Fresh customer lookup failed");
    }

    private static void transactionHistory() {
        find("234");
        TableView<?> table = control(desk, "transactionHistory");
        require(table.isVisible() && table.getItems().size() == 2, "Expected the seeded customer's two entries");
        require(rowText(table, 0).contains("EUR Withdraw") && rowText(table, 1).contains("EUR Deposit"),
                "Expected the seeded withdrawal and deposit, newest first");
        text(desk, "dniInput", "no-customer-" + DNI);
        require(table.getItems().isEmpty(), "Editing DNI left the previous customer's history on screen");
        fire(desk, "findcustomerbtn");
        require(table.getItems().isEmpty(), "Lookup failure showed a previous customer's history");

        selectFixture();
        int before = table.getItems().size();
        dialog("depositbtn", d -> {
            ((ComboBox<?>) control(d, "accountCombo")).getSelectionModel().select(1);
            text(d, "amountInput", "0.27");
            fire(d, "submitButton");
        });
        String latest = rowText(table, 0);
        require(table.getItems().size() == before + 1 && latest.contains("Cash deposit") && latest.contains("+0.27 EUR"),
                "Confirmed deposit did not appear at the top of the history: " + latest);
        selectFixture();
        require(table.getItems().size() == before + 1 && latest.equals(rowText(table, 0)),
                "Reloaded customer history differs from the confirmed posting");

        int oldest = table.getItems().size() - 1;
        table.scrollTo(oldest);
        desk.getRoot().applyCss();
        desk.getRoot().layout();
        require(table.lookupAll(".table-row-cell").stream().filter(n -> n instanceof TableRow)
                        .map(n -> (TableRow<?>) n).anyMatch(row -> row.getIndex() == oldest && !row.isEmpty()),
                "Could not scroll to the oldest transaction");
        require(rowText(table, oldest).contains("Opening deposit"), "Oldest entry belongs to a different customer");
    }

    private static String rowText(TableView<?> table, int row) {
        StringBuilder text = new StringBuilder();
        for (TableColumn<?, ?> column : table.getVisibleLeafColumns()) {
            text.append(column.getCellData(row)).append(' ');
        }
        return text.toString();
    }

    private static void reloadBalance(String expected) {
        selectFixture();
        dialog("depositbtn", d -> balance(d, expected));
    }

    private static void allActionsDisabled() {
        for (String id : new String[]{"depositbtn", "withdrawbtn", "swapbtn", "accountbtn"}) {
            require(((Button) control(desk, id)).isDisabled(), id + " still targets the previous customer");
        }
    }

    private static void find(String dni) {
        text(desk, "dniInput", dni);
        fire(desk, "findcustomerbtn");
    }

    private static void dialog(String open, Consumer<Scene> actions) {
        Button button = control(desk, open);
        require(!button.isDisabled(), "Dialog action disabled: " + open);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean visited = new AtomicBoolean();
        Platform.runLater(() -> {
            Scene modal = showingScene(true);
            try {
                require(modal != null, "Dialog did not open: " + open);
                visited.set(true);
                modal.getRoot().applyCss();
                actions.accept(modal);
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                if (modal != null) modal.getWindow().hide();
            }
        });
        button.fire(); // showAndWait processes the queued dialog interaction.
        if (failure.get() != null) throw new AssertionError(open, failure.get());
        require(visited.get(), "Dialog closed before checks ran: " + open);
    }

    private static <T> String selectedLabel(ComboBox<T> combo) {
        return combo.getConverter().toString(combo.getValue());
    }

    private static void check(String scenario, Runnable action) {
        try {
            action.run();
            System.out.println("PASS: " + scenario);
        } catch (Throwable failure) {
            failures.add(scenario);
            System.err.println("FAIL: " + scenario);
            failure.printStackTrace();
        }
    }

    private static <T> void select(ComboBox<T> combo, String label) {
        for (T item : combo.getItems()) {
            String shown = combo.getConverter() == null ? item.toString() : combo.getConverter().toString(item);
            if (label.equals(shown)) {
                combo.getSelectionModel().select(item);
                return;
            }
        }
        throw new AssertionError("Missing combo item: " + label);
    }

    @SuppressWarnings("unchecked")
    private static <T extends Node> T control(Scene scene, String id) {
        Node node = scene.lookup("#" + id);
        require(node != null, "Missing control #" + id);
        return (T) node;
    }

    private static void fire(Scene scene, String id) {
        Button button = control(scene, id);
        require(!button.isDisabled(), "Disabled action: " + id);
        button.fire();
    }

    private static void text(Scene scene, String id, String value) {
        ((TextField) control(scene, id)).setText(value);
    }

    private static void balance(Scene scene, String expected) {
        money(((Label) control(scene, "balanceLabel")).getText(), expected);
    }

    private static void money(String value, String expected) {
        require(new BigDecimal(value).compareTo(new BigDecimal(expected)) == 0,
                "Expected " + expected + ", got " + value);
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
