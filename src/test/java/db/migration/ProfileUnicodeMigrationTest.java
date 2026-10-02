package db.migration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ProfileUnicodeMigrationTest {
    @Mock
    Context context;

    @Mock
    Connection connection;

    @Mock
    Statement select;

    @Mock
    ResultSet rows;

    @Mock
    PreparedStatement update;

    @BeforeEach
    void setUp() throws Exception {
        when(context.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(select);
        when(select.executeQuery(anyString())).thenReturn(rows);
        when(connection.prepareStatement(anyString())).thenReturn(update);
    }

    @Test
    void repairsOnlyAffectedFieldsAndLeavesSafeRowsAlone() throws Exception {
        UUID nameId = UUID.randomUUID();
        UUID bioId = UUID.randomUUID();
        when(rows.next()).thenReturn(true, true, true, true, false);
        when(rows.getString("display_name")).thenReturn("Ana L&oacute;pez", "Lucía", "Ñandú", null);
        when(rows.getString("bio"))
                .thenReturn(
                        null,
                        "Econom&iacute;a &middot; &lt;b&gt; &amp; &quot; &#39;",
                        "&amp;eacute; &unknown; &#233; <literal> 😀",
                        null);
        when(rows.getObject("id")).thenReturn(nameId, bioId);

        new V11__restore_profile_unicode().migrate(context);

        var writes = inOrder(update);
        writes.verify(update).setString(1, "Ana López");
        writes.verify(update).setString(2, null);
        writes.verify(update).setObject(3, nameId);
        writes.verify(update).executeUpdate();
        writes.verify(update).setString(1, "Lucía");
        writes.verify(update).setString(2, "Economía · &lt;b&gt; &amp; &quot; &#39;");
        writes.verify(update).setObject(3, bioId);
        writes.verify(update).executeUpdate();
        verify(update, times(2)).executeUpdate();
        verify(rows).close();
        verify(select).close();
        verify(update).close();
    }

    @Test
    void databaseFailureIsPropagatedSoFlywayCanRollBack() throws Exception {
        when(rows.next()).thenReturn(true);
        when(rows.getString("display_name")).thenReturn("Mu&ntilde;oz");
        when(rows.getString("bio")).thenReturn(null);
        SQLException failure = new SQLException("write failed");
        when(update.executeUpdate()).thenThrow(failure);

        assertThatThrownBy(() -> new V11__restore_profile_unicode().migrate(context))
                .isSameAs(failure);

        verify(rows).close();
        verify(select).close();
        verify(update).close();
    }
}
