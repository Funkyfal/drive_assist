package com.geely.assist.core;

import java.util.Locale;

/**
 * Pure-Java Russian voice command parser for car controls.
 * Designed to pair with Vosk offline Russian recognition (using {@link #VOSK_GRAMMAR_JSON}).
 */
public final class VoiceCommandParser {

    public enum Action {
        HVAC_POWER,        // argInt: 1=on, 0=off
        HVAC_AC,           // argInt: 1=on, 0=off
        HVAC_DEFROST,      // argInt: 1=on, 0=off (front blower defrost)
        HVAC_REAR_DEFROST, // argInt: 1=on, 0=off
        HVAC_FRONT_HEAT,   // argInt: 1=on, 0=off (electric windshield heat)
        HVAC_FAN_DIR,      // argInt: 1=face, 2=feet, 3=face+feet, 4=glass, 6=glass+feet
        HVAC_TEMP_SET,     // argInt: 16..32 C
        HVAC_TEMP_DELTA,   // argInt: +2 or -2
        HVAC_FAN_SET,      // argInt: 0..8
        HVAC_FAN_DELTA,    // argInt: +2 or -2
        WHEEL_HEAT,        // argInt: 1=on, 0=off
        SEAT_HEAT,         // argStr: "drv"|"psg"|"all", argInt: 0..3
        DRIVE_MODE,        // argInt: 0=eco, 1=comfort, 2=sport
        REGEN_MODE,        // argInt: 0=low, 1=mid, 2=high
        WINDOW_POS,        // argStr: "all"|"fl"|"fr"|"rl"|"rr", argInt: 0=closed, 50=half, 100=open
        TRUNK_OPEN,        // argStr: "front"|"rear"
        OPEN_CARPLAY
    }

    public static final class Command {
        public final Action action;
        public final String argStr;
        public final int argInt;
        public final String confirmation;

        public Command(Action action, String argStr, int argInt, String confirmation) {
            this.action = action;
            this.argStr = argStr;
            this.argInt = argInt;
            this.confirmation = confirmation;
        }
    }

    /**
     * Focused Russian phrase vocabulary for Vosk Grammar mode.
     * Restricting the decoder to car-control words dramatically improves accuracy in road noise.
     */
    public static final String VOSK_GRAMMAR_JSON = "["
            + "\"включи\", \"выключи\", \"отключи\", \"поставь\", \"сделай\", \"открой\", \"закрой\", \"приоткрой\", \"опусти\", \"подними\","
            + "\"обогрев\", \"подогрев\", \"обдув\", \"климат\", \"печку\", \"печка\", \"кондиционер\", \"кондей\", \"поток\", \"воздух\","
            + "\"руль\", \"руля\", \"лобовое\", \"лобового\", \"переднее\", \"переднего\", \"заднее\", \"заднего\", \"стекло\", \"стекла\", \"стёкла\", \"стёкол\","
            + "\"сиденье\", \"сиденья\", \"сидушку\", \"водительское\", \"водительского\", \"пассажирское\", \"пассажирского\", \"все\", \"всё\", \"оба\","
            + "\"лицо\", \"ноги\", \"в\", \"на\", \"и\", \"максимум\", \"минимум\", \"сильнее\", \"слабее\", \"теплее\", \"жарче\", \"холоднее\", \"прохладнее\","
            + "\"режим\", \"эко\", \"комфорт\", \"спорт\", \"рекуперация\", \"рекуперацию\", \"слабая\", \"слабую\", \"средняя\", \"среднюю\", \"сильная\", \"сильную\","
            + "\"окно\", \"окна\", \"окошко\", \"окошки\", \"водительское\", \"пассажирское\", \"задние\", \"передние\", \"наполовину\","
            + "\"багажник\", \"капот\", \"передний\", \"задний\","
            + "\"температура\", \"температуру\", \"градусов\", \"градуса\", \"скорость\", \"вентилятор\", \"уровень\","
            + "\"ноль\", \"один\", \"единицу\", \"два\", \"двойку\", \"три\", \"тройку\", \"четыре\", \"пять\", \"шесть\", \"семь\", \"восемь\","
            + "\"шестнадцать\", \"семнадцать\", \"восемнадцать\", \"девятнадцать\", \"двадцать\", \"двадцать один\", \"двадцать два\", \"двадцать три\", \"двадцать четыре\", \"двадцать пять\", \"двадцать шесть\", \"двадцать семь\", \"двадцать восемь\", \"тридцать\","
            + "\"карплей\", \"кар плей\", \"[unk]\""
            + "]";

    private VoiceCommandParser() { }

    /** Parses a recognized Russian transcript into an executable car command, or null if unrecognized. */
    public static Command parse(String rawText) {
        if (rawText == null) return null;
        String s = rawText.toLowerCase(Locale.forLanguageTag("ru"))
                .replace('ё', 'е')
                .replaceAll("[^а-яa-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (s.isEmpty()) return null;

        boolean wantOff = containsAny(s, "выключи", "отключи", "выруби", "стоп", "ноль");
        boolean wantOn = !wantOff;

        // 1. CarPlay
        if (containsAny(s, "карплей", "кар плей", "carplay")) {
            return new Command(Action.OPEN_CARPLAY, "", 1, "Открываю CarPlay");
        }

        // 1b. Front / Rear Trunk
        if (containsAny(s, "багажник", "капот")) {
            if (containsAny(s, "передн", "капот")) {
                return new Command(Action.TRUNK_OPEN, "front", 1, "Открываю передний багажник");
            }
            return new Command(Action.TRUNK_OPEN, "rear", 1, "Открываю задний багажник");
        }

        // 2. Drive modes
        if (containsAny(s, "эко", "eco")) {
            return new Command(Action.DRIVE_MODE, "", 0, "Режим ECO");
        }
        if (containsAny(s, "комфорт")) {
            return new Command(Action.DRIVE_MODE, "", 1, "Режим Комфорт");
        }
        if (containsAny(s, "спорт")) {
            return new Command(Action.DRIVE_MODE, "", 2, "Режим Спорт");
        }

        // 3. Regen modes
        if (containsAny(s, "рекуперац")) {
            if (containsAny(s, "слаб", "минимум", "один")) {
                return new Command(Action.REGEN_MODE, "", 0, "Рекуперация: слабая");
            }
            if (containsAny(s, "средн", "два")) {
                return new Command(Action.REGEN_MODE, "", 1, "Рекуперация: средняя");
            }
            if (containsAny(s, "сильн", "максимум", "три")) {
                return new Command(Action.REGEN_MODE, "", 2, "Рекуперация: сильная");
            }
        }

        // 4. Windows (окно / окна / окошко / стекла + открой/закрой/приоткрой/опусти/подними)
        boolean windowVerb = containsAny(s, "открой", "закрой", "приоткрой", "опусти", "подними");
        boolean windowNoun = containsAny(s, "окн", "окош", "стекл");
        if (windowVerb && windowNoun && !containsAny(s, "обогрев", "подогрев", "обдув")) {
            int pos;
            String posLbl;
            if (containsAny(s, "закрой", "подними")) {
                pos = 0;
                posLbl = "Закрываю";
            } else if (containsAny(s, "приоткрой", "наполовину")) {
                pos = 40;
                posLbl = "Приоткрываю";
            } else {
                pos = 100;
                posLbl = "Открываю";
            }
            String which = "all";
            String whichLbl = "все окна";
            if (containsAny(s, "водител")) {
                which = "fl";
                whichLbl = "водительское окно";
            } else if (containsAny(s, "пассажир")) {
                which = "fr";
                whichLbl = "пассажирское окно";
            }
            return new Command(Action.WINDOW_POS, which, pos, posLbl + " " + whichLbl);
        }

        // 5. Steering wheel heat
        if (containsAny(s, "рул")) {
            return new Command(Action.WHEEL_HEAT, "", wantOn ? 1 : 0,
                    wantOn ? "Обогрев руля включён" : "Обогрев руля выключен");
        }

        // 6. Seat heat
        if (containsAny(s, "сиден", "сидуш")) {
            String target = "drv";
            String who = "водителя";
            if (containsAny(s, "пассажир")) {
                target = "psg";
                who = "пассажира";
            } else if (containsAny(s, "все", "оба")) {
                target = "all";
                who = "обоих сидений";
            }
            int level = wantOff ? 0 : 2;
            if (containsAny(s, "максимум", "три", "тройк", "сильн")) level = 3;
            else if (containsAny(s, "два", "двойк", "средн")) level = 2;
            else if (containsAny(s, "один", "единиц", "минимум", "слаб")) level = 1;
            else if (wantOff) level = 0;
            String msg = (level == 0)
                    ? ("Подогрев " + who + " выключен")
                    : ("Подогрев " + who + ": уровень " + level);
            return new Command(Action.SEAT_HEAT, target, level, msg);
        }

        // 7. Rear window defrost
        if (containsAny(s, "задн")) {
            return new Command(Action.HVAC_REAR_DEFROST, "", wantOn ? 1 : 0,
                    wantOn ? "Обогрев заднего стекла вкл" : "Обогрев заднего стекла выкл");
        }

        // 8. Front windshield: electric heat vs max defrost blower
        if (containsAny(s, "лобов", "передн")) {
            if (containsAny(s, "обдув")) {
                return new Command(Action.HVAC_DEFROST, "", wantOn ? 1 : 0,
                        wantOn ? "Обдув лобового вкл" : "Обдув лобового выкл");
            }
            return new Command(Action.HVAC_FRONT_HEAT, "", wantOn ? 1 : 0,
                    wantOn ? "Обогрев лобового вкл" : "Обогрев лобового выкл");
        }

        // 9. Airflow direction (лицо / ноги / стекло)
        boolean dirFace = containsAny(s, "лицо", "лица");
        boolean dirFeet = containsAny(s, "ноги", "ног");
        boolean dirGlass = containsAny(s, "стекл") && !windowVerb;
        if (dirFace || dirFeet || dirGlass) {
            if (dirFace && dirFeet) return new Command(Action.HVAC_FAN_DIR, "", 3, "Поток: лицо и ноги");
            if (dirGlass && dirFeet) return new Command(Action.HVAC_FAN_DIR, "", 6, "Поток: стекло и ноги");
            if (dirFace) return new Command(Action.HVAC_FAN_DIR, "", 1, "Поток: в лицо");
            if (dirFeet) return new Command(Action.HVAC_FAN_DIR, "", 2, "Поток: в ноги");
            return new Command(Action.HVAC_FAN_DIR, "", 4, "Поток: на стекло");
        }

        // 10. A/C
        if (containsAny(s, "кондицион", "кондей")) {
            return new Command(Action.HVAC_AC, "", wantOn ? 1 : 0,
                    wantOn ? "Кондиционер включён" : "Кондиционер выключен");
        }

        // 11. Temperature
        if (containsAny(s, "теплее", "жарче")) {
            return new Command(Action.HVAC_TEMP_DELTA, "", 2, "Температура +2°C");
        }
        if (containsAny(s, "холоднее", "прохладнее")) {
            return new Command(Action.HVAC_TEMP_DELTA, "", -2, "Температура −2°C");
        }
        Integer temp = parseTemperature(s);
        if (temp != null && (containsAny(s, "температур", "градус", "климат", "поставь", "сделай"))) {
            return new Command(Action.HVAC_TEMP_SET, "", temp, "Температура " + temp + "°C");
        }

        // 12. Fan speed / climate power
        if (containsAny(s, "обдув", "вентилятор", "климат", "печк")) {
            if (containsAny(s, "сильнее", "больше", "максимум")) {
                return containsAny(s, "максимум")
                        ? new Command(Action.HVAC_FAN_SET, "", 8, "Обдув на максимум")
                        : new Command(Action.HVAC_FAN_DELTA, "", 2, "Обдув сильнее");
            }
            if (containsAny(s, "слабее", "меньше", "минимум")) {
                return containsAny(s, "минимум")
                        ? new Command(Action.HVAC_FAN_SET, "", 1, "Обдув на минимум")
                        : new Command(Action.HVAC_FAN_DELTA, "", -2, "Обдув слабее");
            }
            Integer fanLvl = parseSmallNumber(s);
            if (fanLvl != null && fanLvl >= 1 && fanLvl <= 8) {
                return new Command(Action.HVAC_FAN_SET, "", fanLvl, "Скорость обдува: " + fanLvl);
            }
            return new Command(Action.HVAC_POWER, "", wantOn ? 1 : 0,
                    wantOn ? "Климат включён" : "Климат выключен");
        }

        return null;
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private static Integer parseSmallNumber(String s) {
        if (s.contains("восемь") || s.contains(" 8")) return 8;
        if (s.contains("семь") || s.contains(" 7")) return 7;
        if (s.contains("шесть") || s.contains(" 6")) return 6;
        if (s.contains("пять") || s.contains(" 5")) return 5;
        if (s.contains("четыре") || s.contains(" 4")) return 4;
        if (s.contains("три") || s.contains(" 3")) return 3;
        if (s.contains("два") || s.contains(" 2")) return 2;
        if (s.contains("один") || s.contains(" 1")) return 1;
        return null;
    }

    private static Integer parseTemperature(String s) {
        String[] words = {
                "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать",
                "двадцать один", "двадцать два", "двадцать три", "двадцать четыре",
                "двадцать пять", "двадцать шесть", "двадцать семь", "двадцать восемь",
                "двадцать девять", "тридцать", "двадцать"
        };
        int[] vals = { 16, 17, 18, 19, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 20 };
        for (int i = 0; i < words.length; i++) {
            if (s.contains(words[i])) return vals[i];
        }
        for (int t = 16; t <= 32; t++) {
            if (s.contains(String.valueOf(t))) return t;
        }
        return null;
    }
}
