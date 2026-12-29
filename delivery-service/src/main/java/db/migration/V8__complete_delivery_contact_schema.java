package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import java.sql.*;

/** Upgrades both fresh schemas and installations previously extended by Hibernate. */
public class V8__complete_delivery_contact_schema extends BaseJavaMigration {
    @Override public void migrate(Context context) throws Exception {
        ensureColumn(context.getConnection(), "recipient_name", "VARCHAR(100)");
        ensureColumn(context.getConnection(), "recipient_phone", "VARCHAR(30)");
    }
    private void ensureColumn(Connection connection, String column, String type) throws SQLException {
        try (ResultSet columns = connection.getMetaData().getColumns(connection.getCatalog(), null, null, null)) {
            while (columns.next()) {
                if ("deliveries".equalsIgnoreCase(columns.getString("TABLE_NAME"))
                        && column.equalsIgnoreCase(columns.getString("COLUMN_NAME"))) return;
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE deliveries ADD COLUMN " + column + " " + type + " NULL");
        }
    }
}
