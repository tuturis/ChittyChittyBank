package com.ChittyBankService.Teller;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** JSON messages exchanged by the teller and the server. */
public final class TellerApi {
    private TellerApi() {}

    public static class Command {
        public String requestId;
        public Integer officeId;
        public String name;
        public String dni;
        public BigDecimal amount;
        public String direction;
        public String currency;
        public BigDecimal quantity;
        public BigDecimal quotedRate;
        public BigDecimal quotedFeePercent;
    }

    public static class CustomerView {
        public Integer id;
        public String name;
        public String dni;
        public List<AccountView> accounts = new ArrayList<>();
    }

    public static class AccountView {
        public Integer id;
        public Integer officeId;
        public String currency;
        public BigDecimal balance;
    }

    public static class Quote {
        public BigDecimal rate;
        public BigDecimal feePercent;
        public BigDecimal base;
        public BigDecimal fee;
        public BigDecimal total;
    }
}
