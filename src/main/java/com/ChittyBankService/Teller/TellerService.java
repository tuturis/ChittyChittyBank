package com.ChittyBankService.Teller;

import com.ChittyBankService.Model.*;
import com.ChittyBankService.Teller.TellerApi.*;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.persistence.EntityManager;
import javax.persistence.LockModeType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.http.HttpStatus.*;

@Repository
@Transactional(isolation = Isolation.READ_COMMITTED)
public class TellerService {
    private final EntityManager em;
    private static final BigDecimal MINIMUM_OPENING = new BigDecimal("1000.00");
    private static final BigDecimal MAX_POSTING = new BigDecimal("99999999999999999.99");

    public TellerService(EntityManager em) {
        this.em = em;
    }

    @Transactional(readOnly = true)
    public CustomerView find(String dni) {
        List<Customer> matches = byDni(text(dni, "DNI"));
        if (matches.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "No customer with that DNI.");
        return view(matches.get(0));
    }

    public CustomerView register(Command command) {
        String name = text(command.name, "Name");
        String dni = text(command.dni, "DNI");
        BigDecimal amount = openingAmount(command.amount);
        Branch office = office(command.officeId, LockModeType.PESSIMISTIC_WRITE);
        String signature = TellerReceipt.signature("register", office.getId(), name, dni, amount);
        CustomerView previous = replay(command, signature);
        if (previous != null) return previous;
        if (!byDni(dni).isEmpty()) throw new ResponseStatusException(CONFLICT, "A customer already uses that DNI.");

        Customer customer = new Customer(name, dni, new ArrayList<>());
        customer.setAccounts(new ArrayList<>());
        em.persist(customer);
        office.getCustomers().add(customer);
        openFundedAccount(customer, office, amount);
        return confirm(command, signature, customer);
    }

    public CustomerView open(int customerId, Command command) {
        BigDecimal amount = openingAmount(command.amount);
        Branch office = office(command.officeId, LockModeType.NONE);
        Customer customer = customer(customerId, LockModeType.PESSIMISTIC_WRITE);
        String signature = TellerReceipt.signature("open", customerId, office.getId(), amount);
        CustomerView previous = replay(command, signature);
        if (previous != null) return previous;
        openFundedAccount(customer, office, amount);
        return confirm(command, signature, customer);
    }

    public CustomerView cash(int customerId, int accountId, Command command) {
        BigDecimal value = amount(command.amount, "Cash amount");
        boolean withdraw = "WITHDRAW".equals(command.direction);
        if (!withdraw && !"DEPOSIT".equals(command.direction)) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose deposit or withdrawal.");
        }
        Branch office = office(command.officeId, LockModeType.NONE);
        Customer customer = customer(customerId, LockModeType.NONE);
        Account account = euroAccount(customer, accountId, LockModeType.PESSIMISTIC_WRITE);
        String signature = TellerReceipt.signature("cash", customerId, accountId, office.getId(), command.direction, value);
        CustomerView previous = replay(command, signature);
        if (previous != null) return previous;
        if (withdraw && account.getBalance().compareTo(value) < 0) {
            throw new ResponseStatusException(CONFLICT, "Insufficient account balance for this withdrawal.");
        }
        post(account, withdraw ? value.negate() : value, withdraw ? "Cash withdrawal" : "Cash deposit");
        return confirm(command, signature, customer);
    }

    @Transactional(readOnly = true)
    public List<String> currencies(int officeId) {
        Branch office = office(officeId, LockModeType.NONE);
        return em.createQuery("select distinct s.currency from Branch b join b.accounts s "
                        + "where b = :office and s.customer is null and s.currency <> 'EUR' "
                        + "and exists (select t.id from Ticker t where t.curreny = s.currency and t.rate > 0) "
                        + "order by s.currency", String.class)
                .setParameter("office", office).getResultList();
    }

    @Transactional(readOnly = true)
    public Quote quote(int customerId, int accountId, Command command) {
        euroAccount(customer(customerId, LockModeType.NONE), accountId, LockModeType.NONE);
        Branch office = office(command.officeId, LockModeType.NONE);
        Account stock = stock(office, command.currency);
        return price(command, stock.getCurrency(), office.getFee(), LockModeType.NONE);
    }

    public CustomerView exchange(int customerId, int accountId, Command command) {
        if (command.quotedRate == null || command.quotedFeePercent == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Preview the exchange before confirming.");
        }
        // All settlements acquire locks in the same order. The office lock also
        // keeps its fee and inventory configuration stable during confirmation.
        Branch office = office(command.officeId, LockModeType.PESSIMISTIC_WRITE);
        Customer customer = customer(customerId, LockModeType.NONE);
        Account account = euroAccount(customer, accountId, LockModeType.PESSIMISTIC_WRITE);
        String currency = text(command.currency, "Currency");
        String direction = text(command.direction, "Direction");
        BigDecimal quantity = amount(command.quantity, "Foreign quantity");
        String signature = TellerReceipt.signature("exchange", customerId, accountId, office.getId(),
                direction, currency, quantity, command.quotedRate, command.quotedFeePercent);
        CustomerView previous = replay(command, signature);
        if (previous != null) return previous;
        Account stock = stock(office, currency);
        em.lock(stock, LockModeType.PESSIMISTIC_WRITE);
        Quote terms = price(command, currency, office.getFee(), LockModeType.PESSIMISTIC_READ);
        if (terms.rate.compareTo(command.quotedRate) != 0 || terms.feePercent.compareTo(command.quotedFeePercent) != 0) {
            throw new ResponseStatusException(CONFLICT, "The rate or office fee changed. Preview the exchange again.");
        }
        boolean buy = "BUY".equals(direction);
        if (buy && stock.getBalance().compareTo(quantity) < 0) {
            throw new ResponseStatusException(CONFLICT, "This office has insufficient " + currency + " cash.");
        }
        if (buy && account.getBalance().compareTo(terms.total) < 0) {
            throw new ResponseStatusException(CONFLICT, "Insufficient account balance for the purchase including the fee.");
        }
        String details = (buy ? "Purchase " : "Sale ") + quantity + " " + currency
                + " at " + terms.rate + " EUR, fee " + terms.fee + " EUR";
        post(account, buy ? terms.total.negate() : terms.total, details);
        post(stock, buy ? quantity.negate() : quantity, details);
        return confirm(command, signature, customer);
    }

    private Account stock(Branch office, String currency) {
        if (currency == null || "EUR".equals(currency)) {
            throw new ResponseStatusException(BAD_REQUEST, "Select a foreign currency.");
        }
        for (Account stock : office.getAccounts()) {
            if (stock.getCustomer() == null && currency.equals(stock.getCurrency())) return stock;
        }
        throw new ResponseStatusException(NOT_FOUND, "This office does not handle that currency.");
    }

    private Quote price(Command command, String currency, BigDecimal feePercent, LockModeType lock) {
        boolean buy = "BUY".equals(command.direction);
        if (!buy && !"SELL".equals(command.direction)) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose buy or sell.");
        }
        BigDecimal quantity = amount(command.quantity, "Foreign quantity");
        List<Ticker> tickers = em.createQuery("select t from Ticker t where t.curreny = :currency", Ticker.class)
                .setParameter("currency", currency).setLockMode(lock).getResultList();
        if (tickers.size() != 1 || tickers.get(0).getRate() == null || tickers.get(0).getRate().signum() <= 0) {
            throw new ResponseStatusException(CONFLICT, "No single valid bank rate is available for " + currency + ".");
        }
        if (feePercent == null || feePercent.signum() < 0) {
            throw new ResponseStatusException(CONFLICT, "The office has no valid exchange fee.");
        }
        Quote quote = new Quote();
        quote.rate = tickers.get(0).getRate();
        quote.feePercent = feePercent;
        quote.base = quantity.multiply(quote.rate).setScale(2, RoundingMode.HALF_UP);
        quote.fee = quote.base.multiply(feePercent).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
        quote.total = buy ? quote.base.add(quote.fee) : quote.base.subtract(quote.fee);
        if (quote.total.signum() <= 0 || quote.total.compareTo(MAX_POSTING) > 0) {
            throw new ResponseStatusException(BAD_REQUEST, "The EUR total is outside the supported posting range.");
        }
        return quote;
    }

    private Account euroAccount(Customer customer, int accountId, LockModeType lock) {
        Account account = em.find(Account.class, accountId, lock);
        if (account == null || !customer.getAccounts().contains(account)) {
            throw new ResponseStatusException(NOT_FOUND, "Account not found for the selected customer.");
        }
        if (!"EUR".equals(account.getCurrency())) {
            throw new ResponseStatusException(BAD_REQUEST, "Select a EUR account.");
        }
        return account;
    }

    private void openFundedAccount(Customer customer, Branch office, BigDecimal amount) {
        Account account = new Account(customer);
        account.setBranch(office);
        account.setCurrency("EUR");
        account.setTransactions(new ArrayList<>());
        em.persist(account);
        customer.getAccounts().add(account);
        post(account, amount, "Opening deposit");
    }

    private void post(Account account, BigDecimal amount, String details) {
        Transaction entry = new Transaction(account, amount, details);
        em.persist(entry);
        account.getTransactions().add(entry);
    }

    private List<Customer> byDni(String dni) {
        return em.createQuery("select c from Customer c where c.dni = :dni", Customer.class)
                .setParameter("dni", dni).getResultList();
    }

    private Customer customer(int id, LockModeType lock) {
        Customer customer = em.find(Customer.class, id, lock);
        if (customer == null) throw new ResponseStatusException(NOT_FOUND, "Customer not found.");
        return customer;
    }

    private Branch office(Integer id, LockModeType lock) {
        if (id == null) throw new ResponseStatusException(BAD_REQUEST, "Select an office.");
        Branch office = em.find(Branch.class, id, lock);
        if (office == null) throw new ResponseStatusException(NOT_FOUND, "Office not found.");
        return office;
    }

    private CustomerView replay(Command command, String signature) {
        try {
            if (command.requestId == null || !UUID.fromString(command.requestId).toString().equals(command.requestId)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "A valid request ID is required.");
        }
        TellerReceipt receipt = em.find(TellerReceipt.class, command.requestId);
        if (receipt == null) return null;
        if (!receipt.matches(signature)) {
            throw new ResponseStatusException(CONFLICT, "That request ID was used for a different operation.");
        }
        return view(customer(receipt.customerId(), LockModeType.NONE));
    }

    private CustomerView confirm(Command command, String signature, Customer customer) {
        em.persist(new TellerReceipt(command.requestId, customer.getId(), signature));
        return view(customer);
    }

    private CustomerView view(Customer customer) {
        CustomerView result = new CustomerView();
        result.id = customer.getId();
        result.dni = customer.getDni();
        result.name = customer.getName();
        result.transactions = em.createQuery("select new " + TransactionView.class.getName()
                        + "(t.id, a.id, a.currency, t.details, t.timestamp, t.ammount) "
                        + "from Customer c join c.accounts a join a.transactions t where c = :customer "
                        + "order by t.timestamp desc, t.id desc", TransactionView.class)
                .setParameter("customer", customer).getResultList();
        Map<Integer, BigDecimal> balances = new HashMap<>();
        for (TransactionView posting : result.transactions) {
            balances.merge(posting.accountId, posting.amount, BigDecimal::add);
        }
        for (Account account : customer.getAccounts()) {
            AccountView item = new AccountView();
            item.id = account.getId();
            item.currency = account.getCurrency();
            item.balance = balances.getOrDefault(account.getId(), BigDecimal.ZERO.setScale(2));
            if (account.getBranch() != null) {
                item.officeId = account.getBranch().getId();
            } else if (customer.getBranches().size() == 1) {
                item.officeId = customer.getBranches().get(0).getId();
            }
            result.accounts.add(item);
        }
        result.accounts.sort(Comparator.comparing(account -> account.id));
        return result;
    }

    private static String text(String value, String label) {
        if (value == null || value.trim().isEmpty() || value.trim().length() > 255) {
            throw new ResponseStatusException(BAD_REQUEST, label + " must contain between 1 and 255 characters.");
        }
        return value.trim();
    }

    private static BigDecimal amount(BigDecimal value, String label) {
        if (value == null || value.signum() <= 0 || value.compareTo(MAX_POSTING) > 0
                || value.stripTrailingZeros().scale() > 2) {
            throw new ResponseStatusException(BAD_REQUEST, label + " must be positive and expressed in whole cents.");
        }
        return value.setScale(2);
    }

    private static BigDecimal openingAmount(BigDecimal value) {
        BigDecimal amount = amount(value, "Opening deposit");
        if (amount.compareTo(MINIMUM_OPENING) < 0) {
            throw new ResponseStatusException(BAD_REQUEST, "The opening deposit must be at least EUR 1000.00.");
        }
        return amount;
    }
}
