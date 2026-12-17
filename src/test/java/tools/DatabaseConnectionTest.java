package tools;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DatabaseConnectionTest {
    @Test
    void parseLongSettingUsesDefaultForUnsetOrBlankValues() {
        assertEquals(30000, DatabaseConnection.parseLongSetting("HIKARI_CONNECTIONTIMEOUT", null, 30000, 250, false));
        assertEquals(30000, DatabaseConnection.parseLongSetting("HIKARI_CONNECTIONTIMEOUT", "  ", 30000, 250, false));
    }

    @Test
    void parseLongSettingAcceptsValuesWithinConfiguredBounds() {
        assertEquals(60000, DatabaseConnection.parseLongSetting("HIKARI_CONNECTIONTIMEOUT", "60000", 30000, 250, false));
        assertEquals(0, DatabaseConnection.parseLongSetting("HIKARI_IDLETIMEOUT", "0", 600000, 10000, true));
    }

    @Test
    void parseLongSettingRejectsInvalidOrOutOfRangeValues() {
        assertThrows(IllegalArgumentException.class,
                () -> DatabaseConnection.parseLongSetting("HIKARI_CONNECTIONTIMEOUT", "not-a-number", 30000, 250, false));
        assertThrows(IllegalArgumentException.class,
                () -> DatabaseConnection.parseLongSetting("HIKARI_CONNECTIONTIMEOUT", "249", 30000, 250, false));
        assertThrows(IllegalArgumentException.class,
                () -> DatabaseConnection.parseLongSetting("HIKARI_IDLETIMEOUT", "-1", 600000, 10000, true));
    }
}
