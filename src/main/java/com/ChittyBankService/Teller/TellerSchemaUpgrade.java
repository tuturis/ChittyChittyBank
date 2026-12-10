package com.ChittyBankService.Teller;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;

/**
 * Hibernate 5 creates fresh decimal columns but does not widen existing ones
 * with ddl-auto=update. Inspect the populated MySQL schema on startup.
 */
@Component
@DependsOn("entityManagerFactory")
public class TellerSchemaUpgrade implements InitializingBean {
    private final DataSource database;

    public TellerSchemaUpgrade(DataSource database) {
        this.database = database;
    }

    @Override
    public void afterPropertiesSet() throws SQLException {
        try (Connection connection = database.getConnection()) {
            if (!"MySQL".equals(connection.getMetaData().getDatabaseProductName())) return;
            widen(connection, "Branch", "fee", 19, 6);
            widen(connection, "Ticker", "rate", 30, 8);
        }
    }

    private void widen(Connection connection, String table, String column, int precision, int scale) throws SQLException {
        DatabaseMetaData metadata = connection.getMetaData();
        String nullability;
        try (ResultSet existing = metadata.getColumns(connection.getCatalog(), null, table, column)) {
            if (!existing.next()) throw new SQLException("Missing teller column " + table + "." + column);
            int oldSize = existing.getInt("COLUMN_SIZE");
            int oldScale = existing.getInt("DECIMAL_DIGITS");
            int integerDigits = Math.max(oldSize - oldScale, precision - scale);
            scale = Math.max(scale, oldScale);
            precision = integerDigits + scale;
            int type = existing.getInt("DATA_TYPE");
            if ((type == Types.DECIMAL || type == Types.NUMERIC) && oldScale == scale && oldSize == precision) return;
            nullability = existing.getInt("NULLABLE") == DatabaseMetaData.columnNoNulls ? " NOT NULL" : " NULL";
        }
        // The only identifiers passed here are the two fixed entity columns above.
        String ddl = "ALTER TABLE `" + table + "` MODIFY COLUMN `" + column + "` DECIMAL("
                + precision + "," + scale + ")" + nullability;
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(ddl);
        }
    }
}
