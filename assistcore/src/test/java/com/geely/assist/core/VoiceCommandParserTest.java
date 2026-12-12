package com.geely.assist.core;

import com.geely.assist.core.VoiceCommandParser.Action;
import com.geely.assist.core.VoiceCommandParser.Command;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class VoiceCommandParserTest {

    @Test
    public void parsesHeatersAndDefrost() {
        Command c1 = VoiceCommandParser.parse("включи обогрев руля");
        assertNotNull(c1);
        assertEquals(Action.WHEEL_HEAT, c1.action);
        assertEquals(1, c1.argInt);

        Command c2 = VoiceCommandParser.parse("выключи подогрев водительского сиденья");
        assertNotNull(c2);
        assertEquals(Action.SEAT_HEAT, c2.action);
        assertEquals("drv", c2.argStr);
        assertEquals(0, c2.argInt);

        Command c3 = VoiceCommandParser.parse("подогрев пассажирского сиденья на максимум");
        assertNotNull(c3);
        assertEquals(Action.SEAT_HEAT, c3.action);
        assertEquals("psg", c3.argStr);
        assertEquals(3, c3.argInt);

        Command c4 = VoiceCommandParser.parse("включи обогрев лобового стекла");
        assertNotNull(c4);
        assertEquals(Action.HVAC_FRONT_HEAT, c4.action);
        assertEquals(1, c4.argInt);

        Command c5 = VoiceCommandParser.parse("включи обдув лобового");
        assertNotNull(c5);
        assertEquals(Action.HVAC_DEFROST, c5.action);
        assertEquals(1, c5.argInt);

        Command c6 = VoiceCommandParser.parse("выключи обогрев заднего стекла");
        assertNotNull(c6);
        assertEquals(Action.HVAC_REAR_DEFROST, c6.action);
        assertEquals(0, c6.argInt);
    }

    @Test
    public void parsesAirflowClimateAndWindows() {
        Command dir1 = VoiceCommandParser.parse("поток в лицо и ноги");
        assertNotNull(dir1);
        assertEquals(Action.HVAC_FAN_DIR, dir1.action);
        assertEquals(3, dir1.argInt);

        Command dir2 = VoiceCommandParser.parse("воздух на стекло и ноги");
        assertNotNull(dir2);
        assertEquals(Action.HVAC_FAN_DIR, dir2.action);
        assertEquals(6, dir2.argInt);

        Command temp = VoiceCommandParser.parse("поставь температуру двадцать два градуса");
        assertNotNull(temp);
        assertEquals(Action.HVAC_TEMP_SET, temp.action);
        assertEquals(22, temp.argInt);

        Command w1 = VoiceCommandParser.parse("открой водительское окно");
        assertNotNull(w1);
        assertEquals(Action.WINDOW_POS, w1.action);
        assertEquals("fl", w1.argStr);
        assertEquals(100, w1.argInt);

        Command w2 = VoiceCommandParser.parse("закрой все окна");
        assertNotNull(w2);
        assertEquals(Action.WINDOW_POS, w2.action);
        assertEquals("all", w2.argStr);
        assertEquals(0, w2.argInt);
    }

    @Test
    public void parsesDriveModesRegenAndUnknown() {
        Command dm = VoiceCommandParser.parse("включи режим спорт");
        assertNotNull(dm);
        assertEquals(Action.DRIVE_MODE, dm.action);
        assertEquals(2, dm.argInt);

        Command rg = VoiceCommandParser.parse("сильная рекуперация");
        assertNotNull(rg);
        assertEquals(Action.REGEN_MODE, rg.action);
        assertEquals(2, rg.argInt);

        assertNull(VoiceCommandParser.parse("привет как дела"));
    }
}
