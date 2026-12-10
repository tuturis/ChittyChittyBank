package com.ChittyBankService;

import com.ChittyBankService.Model.Account;
import com.ChittyBankService.Model.Branch;
import com.ChittyBankService.Model.Customer;
import com.ChittyBankService.Model.Ticker;
import com.ChittyBankService.Model.Transaction;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import javax.persistence.EntityManager;
import javax.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assert.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@RunWith(SpringRunner.class)
@SpringBootTest(classes = ChittyChittyBankApplication.class)
@AutoConfigureMockMvc
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@ActiveProfiles("server")
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.show-sql=false",
        "spring.application.name=teller-workflows-test"
})
public class TellerWorkflowsTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private TransactionTemplate tx;
    @Autowired private JdbcTemplate jdbc;
    @PersistenceContext private EntityManager em;

    private final String dni = "desk-" + UUID.randomUUID();
    private int openingOffice, counter, owner, account, stock;
    private String operations;

    // Each test starts with its own offices, customer, account and stock. Separate
    // committed transactions make these visible to concurrent HTTP callers.
    @Before
    public void existingCustomerAndOfficeStock() {
        tx.execute(status -> {
            Branch origin = office("Opening office");
            Branch desk = office("Rue de Rivoli");
            openingOffice = origin.getId();
            counter = desk.getId();
            Customer customer = new Customer();
            customer.setDni(dni);
            customer.setName("Existing customer");
            customer.setAccounts(new ArrayList<>());
            customer.setBranches(new ArrayList<>());
            em.persist(customer);
            owner = customer.getId();
            origin.getCustomers().add(customer);
            customer.getBranches().add(origin);
            Account eur = fundedAccount(origin, customer, "EUR", "2000.00");
            customer.getAccounts().add(eur);
            account = eur.getId();
            Account cash = fundedAccount(desk, null, "CAD", "1200.00");
            desk.getAccounts().add(cash);
            stock = cash.getId();
            if (em.createQuery("select t from Ticker t where t.curreny = 'CAD'").getResultList().isEmpty()) {
                em.persist(new Ticker("CAD", new BigDecimal("0.679479")));
            }
            em.flush();
            jdbc.update("update Ticker set rate = 0.679479 where curreny = 'CAD'");
            jdbc.update("update Branch set fee = 2.5 where id = ?", counter);
            return null;
        });
        operations = "/teller/customers/" + owner + "/accounts/" + account;
    }

    private Branch office(String name) {
        Branch branch = new Branch();
        branch.setName(name);
        branch.setAccounts(new ArrayList<>());
        branch.setCustomers(new ArrayList<>());
        em.persist(branch);
        return branch;
    }

    private Account fundedAccount(Branch office, Customer customer, String currency, String funds) {
        Account result = new Account();
        result.setCurrency(currency);
        result.setCustomer(customer);
        result.setBranch(office);
        result.setTransactions(new ArrayList<>());
        em.persist(result);
        Transaction entry = new Transaction(result, new BigDecimal(funds), "Fixture opening");
        em.persist(entry);
        result.getTransactions().add(entry);
        return result;
    }

    @Test
    public void historySpansOnlyThisCustomersAccountsInNewestFirstOrder() throws Exception {
        int extra = tx.execute(status -> {
            Customer customer = em.find(Customer.class, owner);
            Account savings = fundedAccount(em.find(Branch.class, openingOffice), customer, "GBP", "25.50");
            customer.getAccounts().add(savings);
            // Older records can belong to the account through its collection alone.
            Transaction legacy = new Transaction(null, new BigDecimal("-0.12"), "Archived withdrawal");
            em.persist(legacy);
            savings.getTransactions().add(legacy);
            em.flush();
            jdbc.update("update Transaction set timestamp = ? where id = ?", new Timestamp(946684800000L), legacy.getId());
            jdbc.update("update Transaction set timestamp = ? where account_id in (?, ?)",
                    new Timestamp(1609459200000L), account, savings.getId());
            return savings.getId();
        });
        success("/teller/customers", registration("another-" + dni, "3100.00"));
        JsonNode rows = find(dni).path("transactions");
        assertTrue("Expected a transaction list", rows.isArray());
        assertEquals(3, rows.size());
        assertHistoryEntry(rows.get(0), extra, "GBP", "25.50", "Fixture opening");
        assertHistoryEntry(rows.get(1), account, "EUR", "2000.00", "Fixture opening");
        assertEquals(1609459200000L, rows.get(0).path("timestamp").asLong());
        assertEquals(1609459200000L, rows.get(1).path("timestamp").asLong());
        assertTrue(rows.get(0).path("id").asInt() > rows.get(1).path("id").asInt());
        assertHistoryEntry(rows.get(2), extra, "GBP", "-0.12", "Archived withdrawal");
        assertEquals(946684800000L, rows.get(2).path("timestamp").asLong());
        int undated = rows.get(0).get("id").asInt();
        jdbc.update("update Transaction set timestamp = null where id = ?", undated);
        JsonNode last = find(dni).path("transactions").get(2);
        assertEquals(undated, last.get("id").asInt());
        assertTrue(last.get("timestamp").isNull());
    }

    @Test
    public void historyIncludesConfirmedCashImmediatelyAndMatchesIndependentLookup() throws Exception {
        ObjectNode withdraw = command("0.17").put("direction", "WITHDRAW");
        JsonNode transactions = success(operations + "/cash", withdraw).path("transactions");
        assertEquals(2, transactions.size());
        JsonNode newest = transactions.get(0);
        assertHistoryEntry(newest, account, "EUR", "-0.17", "Cash withdrawal");
        assertTrue(newest.path("timestamp").isIntegralNumber());
        assertEquals(transactions, find(dni).path("transactions"));
        assertEquals(transactions, success(operations + "/cash", withdraw).path("transactions"));
    }

    private void assertHistoryEntry(JsonNode entry, int accountId, String currency, String amount, String details) {
        assertTrue(entry.path("id").asInt() > 0);
        assertEquals(accountId, entry.path("accountId").asInt());
        assertEquals(currency, entry.path("currency").asText());
        decimal(amount, entry.get("amount"));
        assertEquals(details, entry.path("details").asText());
    }

    @Test
    public void onboardingRegistersCustomerAndFirstAccountTogetherAtMinimum() throws Exception {
        ObjectNode request = registration("new-" + dni, "1000.00");
        JsonNode registered = success("/teller/customers", request);
        int customerId = registered.get("id").intValue();
        int newAccount = registered.get("accounts").get(0).get("id").intValue();
        JsonNode found = find("new-" + dni);
        assertEquals(customerId, found.get("id").intValue());
        assertEquals("New customer", found.get("name").asText());
        assertEquals(1, found.get("accounts").size());
        assertAccount(found, newAccount, counter, "1000.00");
        assertLedger(newAccount, 1, "1000.00");
        assertEquals(customerId, success("/teller/customers", request).get("id").intValue());
        assertLedger(newAccount, 1, "1000.00");
    }

    @Test
    public void onboardingRejectsBelowMinimumBlankNameAndDuplicateDniAtomically() throws Exception {
        long[] before = rowCounts();
        ObjectNode request = registration("invalid-" + dni, "999.99");
        rejected("/teller/customers", request, 400);
        rejected("/teller/customers", registration("invalid-" + dni, "1000.00").put("name", " "), 400);
        rejected("/teller/customers", registration(" ", "1000.00"), 400);
        rejected("/teller/customers", registration(dni, "1000.00"), 409);
        assertArrayEquals(before, rowCounts());
        mvc.perform(get("/teller/customers").param("dni", "invalid-" + dni)).andExpect(status().isNotFound());
        assertAccount(find(dni), account, openingOffice, "2000.00");
    }

    @Test
    public void onboardingOpensAdditionalAccountAtDifferentOfficeAndReplaysOnce() throws Exception {
        String path = "/teller/customers/" + owner + "/accounts";
        long[] before = rowCounts();
        rejected(path, command("999.99"), 400);
        assertArrayEquals(before, rowCounts());
        ObjectNode request = command("1000.01");
        success(path, request);
        success(path, request);
        JsonNode found = find(dni);
        assertEquals(2, found.get("accounts").size());
        assertAccount(found, account, openingOffice, "2000.00");
        for (JsonNode candidate : found.get("accounts")) {
            int id = candidate.get("id").intValue();
            if (id != account) {
                assertAccount(found, id, counter, "1000.01");
                assertLedger(id, 1, "1000.01");
                return;
            }
        }
        fail("No additional account found");
    }

    @Test
    public void cashPostsExactCentsAtAnyOfficeAndAllowsFullBalanceWithdrawal() throws Exception {
        String path = operations + "/cash";
        ObjectNode deposit = command("0.10").put("direction", "DEPOSIT");
        assertAccount(success(path, deposit), account, openingOffice, "2000.10");
        success(path, deposit);
        rejected(path, deposit.deepCopy().put("amount", "0.20"), 409);
        assertLedger(account, 2, "2000.10");
        assertAccount(success(path, command("2000.10").put("direction", "WITHDRAW")),
                account, openingOffice, "0.00");
        assertAccount(find(dni), account, openingOffice, "0.00");
        assertLedger(account, 3, "0.00");
    }

    @Test
    public void cashRejectsInvalidInputAndOverdraftWithNoPersistedChange() throws Exception {
        long[] before = rowCounts();
        for (String value : Arrays.asList("0", "-1", "0.001", "invalid")) {
            rejected(operations + "/cash", command(value).put("direction", "DEPOSIT"), 400);
        }
        rejected(operations + "/cash", command("2000.01").put("direction", "WITHDRAW"), 409);
        assertArrayEquals(before, rowCounts());
        assertLedger(account, 1, "2000.00");
    }

    @Test
    public void cashCompetingWithdrawalsCannotOverdraw() throws Exception {
        Callable<Integer> withdraw = () -> postResult(operations + "/cash",
                command("1500.00").put("direction", "WITHDRAW")).getResponse().getStatus();
        assertEquals(Arrays.asList(200, 409), race(withdraw, withdraw));
        assertLedger(account, 2, "500.00");
    }

    @Test
    public void cashConcurrentRetriesOfOneCommandPostOnce() throws Exception {
        ObjectNode deposit = command("125.40").put("direction", "DEPOSIT");
        Callable<Integer> retry = () -> postResult(operations + "/cash", deposit).getResponse().getStatus();
        assertEquals(Arrays.asList(200, 200), race(retry, retry));
        assertAccount(find(dni), account, openingOffice, "2125.40");
        assertLedger(account, 2, "2125.40");
    }

    @Test
    public void exchangeQuotesAndSettlesWorkedBuyAndSellAgainstOfficeStock() throws Exception {
        JsonNode currencies = body(mvc.perform(get("/teller/offices/" + counter + "/currencies"))
                .andExpect(status().isOk()).andReturn());
        assertTrue(currencies.isArray());
        assertTrue(currencies.toString(), containsCurrency(currencies, "CAD"));
        long[] before = rowCounts();
        ObjectNode buy = fx("BUY", "1000");
        JsonNode buyQuote = success(operations + "/exchange/quote", buy);
        decimal("0.679479", buyQuote.get("rate"));
        decimal("2.5", buyQuote.get("feePercent"));
        decimal("679.48", buyQuote.get("base"));
        decimal("16.99", buyQuote.get("fee"));
        decimal("696.47", buyQuote.get("total"));
        assertArrayEquals(before, rowCounts());
        ObjectNode purchase = confirmation(buy, buyQuote);
        assertAccount(success(operations + "/exchange", purchase), account, openingOffice, "1303.53");
        success(operations + "/exchange", purchase);
        assertLedger(account, 2, "1303.53");
        assertLedger(stock, 2, "200.00");
        ObjectNode sell = fx("SELL", "1000");
        JsonNode sellQuote = success(operations + "/exchange/quote", sell);
        decimal("662.49", sellQuote.get("total"));
        success(operations + "/exchange", confirmation(sell, sellQuote));
        assertAccount(find(dni), account, openingOffice, "1966.02");
        assertLedger(account, 3, "1966.02");
        assertLedger(stock, 3, "1200.00");
    }

    @Test
    public void exchangeRejectsInsufficientOfficeStockAndCustomerFundsIncludingFee() throws Exception {
        long[] before = rowCounts();
        ObjectNode insufficientStock = confirmAtFixtureRate(fx("BUY", "1200.01"));
        rejected(operations + "/exchange", insufficientStock, 409);
        assertArrayEquals(before, rowCounts());
        tx.execute(status -> {
            Account selected = em.find(Account.class, account);
            Transaction entry = new Transaction(selected, new BigDecimal("-1320.52"), "Fixture withdrawal");
            em.persist(entry);
            selected.getTransactions().add(entry);
            return null;
        });
        // The €679.48 principal is available, but the €696.47 total is not.
        before = rowCounts();
        rejected(operations + "/exchange", confirmAtFixtureRate(fx("BUY", "1000")), 409);
        assertArrayEquals(before, rowCounts());
        assertLedger(stock, 1, "1200.00");
        assertLedger(account, 2, "679.48");
    }

    @Test
    public void exchangeStaleQuoteRequiresNewConfirmation() throws Exception {
        ObjectNode buy = fx("BUY", "100");
        JsonNode quote = success(operations + "/exchange/quote", buy);
        jdbc.update("update Branch set fee = 3.75 where id = ?", counter);
        long[] before = rowCounts();
        rejected(operations + "/exchange", confirmation(buy, quote), 409);
        assertArrayEquals(before, rowCounts());
        assertLedger(stock, 1, "1200.00");
        assertLedger(account, 1, "2000.00");
    }

    @Test
    public void exchangeConcurrentPurchasesCannotOversellOfficeStock() throws Exception {
        int secondAccount = tx.execute(status -> {
            Customer customer = em.find(Customer.class, owner);
            Account extra = fundedAccount(em.find(Branch.class, openingOffice), customer, "EUR", "2000.00");
            customer.getAccounts().add(extra);
            return extra.getId();
        });
        String other = "/teller/customers/" + owner + "/accounts/" + secondAccount;
        Callable<Integer> first = () -> postResult(operations + "/exchange",
                confirmAtFixtureRate(fx("BUY", "1000"))).getResponse().getStatus();
        Callable<Integer> second = () -> postResult(other + "/exchange",
                confirmAtFixtureRate(fx("BUY", "1000"))).getResponse().getStatus();
        assertEquals(Arrays.asList(200, 409), race(first, second));
        assertLedger(stock, 2, "200.00");
        BigDecimal combined = balance(account).add(balance(secondAccount));
        assertEquals(0, new BigDecimal("3303.53").compareTo(combined));
    }

    private ObjectNode registration(String number, String funding) {
        return command(funding).put("dni", number).put("name", "New customer");
    }

    private ObjectNode command(String amount) {
        return json.createObjectNode().put("officeId", counter).put("amount", amount)
                .put("requestId", UUID.randomUUID().toString());
    }

    private ObjectNode fx(String direction, String quantity) {
        return json.createObjectNode().put("officeId", counter).put("direction", direction)
                .put("currency", "CAD").put("quantity", quantity);
    }

    private ObjectNode confirmAtFixtureRate(ObjectNode request) {
        return request.put("quotedRate", "0.679479").put("quotedFeePercent", "2.5")
                .put("requestId", UUID.randomUUID().toString());
    }

    private ObjectNode confirmation(ObjectNode request, JsonNode quote) {
        return request.deepCopy().put("quotedRate", quote.get("rate").asText())
                .put("quotedFeePercent", quote.get("feePercent").asText())
                .put("requestId", UUID.randomUUID().toString());
    }

    private MvcResult postResult(String path, ObjectNode command) throws Exception {
        return mvc.perform(post(path).contentType(APPLICATION_JSON).content(json.writeValueAsBytes(command))).andReturn();
    }

    private JsonNode success(String path, ObjectNode command) throws Exception {
        MvcResult result = postResult(path, command);
        assertEquals(path + " " + result.getResponse().getContentAsString(), 200, result.getResponse().getStatus());
        return body(result);
    }

    private void rejected(String path, ObjectNode command, int code) throws Exception {
        MvcResult result = postResult(path, command);
        assertEquals(path + " " + result.getResponse().getContentAsString(), code, result.getResponse().getStatus());
        assertFalse("Expected a reason for rejection", body(result).path("message").asText().trim().isEmpty());
    }

    private JsonNode find(String number) throws Exception {
        return body(mvc.perform(get("/teller/customers").param("dni", number)).andExpect(status().isOk()).andReturn());
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    private void assertAccount(JsonNode customer, int id, int office, String amount) {
        for (JsonNode item : customer.get("accounts")) {
            if (item.get("id").intValue() == id) {
                assertEquals(office, item.get("officeId").intValue());
                assertEquals("EUR", item.get("currency").asText());
                decimal(amount, item.get("balance"));
                return;
            }
        }
        fail("Missing account " + id + " for customer " + customer);
    }

    private void decimal(String expected, JsonNode actual) {
        assertNotNull("Missing decimal value " + expected, actual);
        assertEquals("Expected " + expected + ", got " + actual, 0,
                new BigDecimal(expected).compareTo(new BigDecimal(actual.asText())));
    }

    private boolean containsCurrency(JsonNode currencies, String code) {
        for (JsonNode value : currencies) if (code.equals(value.asText())) return true;
        return false;
    }

    private BigDecimal balance(int id) {
        return jdbc.queryForObject("select sum(ammount) from Transaction where account_id = ?", BigDecimal.class, id);
    }

    private void assertLedger(int id, int entries, String expected) {
        assertEquals(Integer.valueOf(entries), jdbc.queryForObject(
                "select count(*) from Transaction where account_id = ?", Integer.class, id));
        assertEquals(0, new BigDecimal(expected).compareTo(balance(id)));
    }

    private long[] rowCounts() {
        return new long[]{
                jdbc.queryForObject("select count(*) from Customer", Long.class),
                jdbc.queryForObject("select count(*) from Account", Long.class),
                jdbc.queryForObject("select count(*) from Transaction", Long.class)
        };
    }

    private List<Integer> race(Callable<Integer> first, Callable<Integer> second) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> a = callers.submit(() -> { start.await(10, SECONDS); return first.call(); });
            Future<Integer> b = callers.submit(() -> { start.await(10, SECONDS); return second.call(); });
            List<Integer> results = Arrays.asList(a.get(30, SECONDS), b.get(30, SECONDS));
            results.sort(Integer::compareTo);
            return results;
        } finally {
            callers.shutdownNow();
        }
    }
}
