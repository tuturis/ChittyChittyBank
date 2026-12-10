package com.ChittyBankService.Teller;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.Id;
import java.math.BigDecimal;

/** The receipt and ledger entries commit together. Retrying the same command is safe. */
@Entity
public class TellerReceipt {
    @Id
    @Column(length = 36)
    private String requestId;
    @Column(nullable = false)
    private Integer customerId;
    @Column(nullable = false, length = 1536)
    private String signature;

    protected TellerReceipt() {}

    TellerReceipt(String requestId, Integer customerId, String signature) {
        this.requestId = requestId;
        this.customerId = customerId;
        this.signature = signature;
    }

    Integer customerId() { return customerId; }
    boolean matches(String command) { return signature.equals(command); }

    static String signature(Object... fields) {
        StringBuilder result = new StringBuilder();
        for (Object field : fields) {
            String value = field instanceof BigDecimal
                    ? ((BigDecimal) field).stripTrailingZeros().toString() : field.toString();
            result.append(value.length()).append(':').append(value);
        }
        return result.toString();
    }
}
