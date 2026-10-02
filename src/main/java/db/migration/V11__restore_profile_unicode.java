package db.migration;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Objects;
import java.util.regex.Pattern;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.web.util.HtmlUtils;

/** Repairs the non-ASCII named entities produced by the legacy profile sanitizer. */
public class V11__restore_profile_unicode extends BaseJavaMigration {
    private static final Pattern NAMED_ENTITY = Pattern.compile("&[A-Za-z][A-Za-z0-9]*;");

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement select = context.getConnection().createStatement();
                ResultSet users = select.executeQuery(
                        "SELECT id, display_name, bio FROM users WHERE display_name LIKE '%&%;%' OR bio LIKE '%&%;%'");
                PreparedStatement update = context.getConnection()
                        .prepareStatement("UPDATE users SET display_name = ?, bio = ? WHERE id = ?")) {
            while (users.next()) {
                String displayName = users.getString("display_name");
                String bio = users.getString("bio");
                String repairedName = restoreUnicode(displayName);
                String repairedBio = restoreUnicode(bio);
                if (!Objects.equals(displayName, repairedName) || !Objects.equals(bio, repairedBio)) {
                    update.setString(1, repairedName);
                    update.setString(2, repairedBio);
                    update.setObject(3, users.getObject("id"));
                    update.executeUpdate();
                }
            }
        }
    }

    private static String restoreUnicode(String value) {
        if (value == null) {
            return null;
        }
        return NAMED_ENTITY.matcher(value).replaceAll(match -> {
            String decoded = HtmlUtils.htmlUnescape(match.group());
            // Preserve ASCII/HTML escapes, unknown references and nested amp escapes.
            return decoded.codePoints().allMatch(codePoint -> codePoint > 127) ? decoded : match.group();
        });
    }
}
