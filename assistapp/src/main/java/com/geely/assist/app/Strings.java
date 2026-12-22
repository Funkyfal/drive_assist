package com.geely.assist.app;

import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Complete instant-switch localization for Smart Geely:
 *   - "ru" : Русский (default)
 *   - "be" : Беларуская (літаратурная беларуская мова)
 *   - "en" : English
 *
 * Supports exact dictionary lookup + structured dynamic phrase translation (prefixes, suffixes, units)
 * + recursive View tree translation for switches/dialogs.
 */
final class Strings {
    static final String KEY_LANG = "app_lang";
    static volatile String lang = "ru";

    private static final Map<String, String> BE = new HashMap<>();
    private static final Map<String, String> EN = new HashMap<>();
    // Ordered longest-first for dynamic substring/prefix replacement
    private static final Map<String, String> BE_PARTS = new LinkedHashMap<>();
    private static final Map<String, String> EN_PARTS = new LinkedHashMap<>();

    static {
        // ---- Settings tabs & navigation ----
        add("Виджеты", "Віджэты", "Widgets");
        add("Отображение", "Адлюстраванне", "Display");
        add("Звуки", "Гукі", "Sounds");
        add("CarPlay", "CarPlay", "CarPlay");
        add("Система", "Сістэма", "System");
        add("Витрина", "Вітрына", "App Store");
        add("Настройки", "Налады", "Settings");
        add("Закрыть", "Закрыць", "Close");
        add("✕  Закрыть", "✕  Закрыць", "✕  Close");
        add("Готово", "Гатова", "Done");
        add("Готово ✓", "Гатова ✓", "Done ✓");
        add("Отмена", "Адмена", "Cancel");
        add("Сохранить", "Захаваць", "Save");
        add("Сохраняем", "Захоўваем", "Saving");
        add("Сбросить", "Скінуць", "Reset");
        add("Сброс", "Скід", "Reset");
        add("Удалить", "Выдаліць", "Delete");
        add("Обновить", "Абнавіць", "Update");
        add("Открыть", "Адкрыць", "Open");
        add("Скачать", "Спампаваць", "Download");
        add("Установить", "Усталяваць", "Install");
        add("Установлено", "Усталявана", "Installed");
        add("Не установлено", "Не ўсталявана", "Not installed");
        add("Приложения", "Праграмы", "Apps");
        add("Файлы", "Файлы", "Files");
        add("Назад", "Назад", "Back");
        add("Добавить", "Дадаць", "Add");
        add("Создать", "Стварыць", "Create");
        add("Применить", "Прымяніць", "Apply");
        add("Запустить", "Запусціць", "Launch");
        add("Забыть", "Забыць", "Forget");
        add("Редактировать", "Рэдагаваць", "Edit");
        add("На главную страницу", "На галоўную старонку", "Home Screen");
        add("На главный экран Geely", "На галоўны экран Geely", "Geely Home Screen");

        // ---- Settings tab descriptions & right showcase pane ----
        add("Нажмите ⓘ рядом с любой настройкой, чтобы увидеть подробное описание.",
            "Націсніце ⓘ побач з любой наладай, каб убачыць падрабязнае апісанне.",
            "Tap ⓘ next to any setting to see its detailed description.");
        add("Нажмите на авто, чтобы повернуть ракурс",
            "Націсніце на аўто, каб павярнуць ракурс",
            "Tap the car to rotate the angle");
        add("Настройка виджетов и страниц рабочего стола (до 10 экранов). Последний виджет «Настройки» и его экран защищены от удаления.",
            "Налада віджэтаў і старонак працоўнага стала (да 10 экранаў). Апошні віджэт «Налады» і яго экран абаронены ад выдалення.",
            "Configure dashboard widgets and pages (up to 10 screens). The last Settings widget and its screen are protected from deletion.");
        add("Выбор светлой или тёмной темы, толщины шрифта и линий иконок, а также загрузка своих обоев с телефона по QR-коду.",
            "Выбар светлай або цёмнай тэмы, таўшчыні шрыфту і ліній іконак, а таксама загрузка сваіх шпалер з тэлефона па QR-кодзе.",
            "Choose light or dark theme, font and icon stroke weight, and upload custom wallpapers from your phone via QR code.");
        add("Оповещение о превышении скорости (порог, кулдаун, свой звук по QR), а также звуки автомобиля.",
            "Апавяшчэнне аб перавышэнні хуткасці (парог, інтэрвал, свой гук па QR), а таксама гукі аўтамабіля.",
            "Speed limit alert (threshold, cooldown, custom sound via QR) and vehicle sounds.");
        add("Беспроводной и проводной Apple CarPlay, настройка подключения.",
            "Бесправадны і правадны Apple CarPlay, налада падключэння.",
            "Wireless and wired Apple CarPlay connection settings.");
        add("Язык интерфейса, обновления по воздуху (OTA), комплектация, шторка и режим ТО.",
            "Мова інтэрфейсу, абнаўленні па паветры (OTA), камплектацыя, шторка і рэжым ТА.",
            "Interface language, OTA updates, vehicle trim, status bar, and Service Mode.");
        add("Каталог проверенных приложений (YouTube, Яндекс Музыка, Spotify и др.) с тихой установкой в один клик.",
            "Каталог правераных праграм (YouTube, Яндэкс Музыка, Spotify і інш.) з ціхай усталёўкай у адзін клік.",
            "Curated app store (YouTube, Yandex Music, Spotify, etc.) with one-tap silent installation.");

        // ---- Language & System ----
        add("Показания и датчики", "Паказанні і датчыкі", "Readings & Sensors");
        add("Обогревы и климат", "Абаграванне і клімат", "Heaters & Climate");
        add("Управление автомобилем", "Кіраванне аўтамабілем", "Vehicle Controls");
        add("Мультимедиа и голос", "Мультымедыя і голас", "Media & Voice");
        add("Система и навигация", "Сістэма і навігацыя", "System & Navigation");
        add("Язык интерфейса", "Мова інтэрфейсу", "Interface Language");
        add("Автовключение Wi-Fi после запуска авто", "Аўтаўключэнне Wi-Fi пасля запуску аўто", "Auto-Enable Wi-Fi on Car Start");
        add("Дворники", "Шклоачышчальнікі", "Wipers");
        add("Сервисный режим стеклоочистителей (в паркинге)", "Сэрвісны рэжым шклоачышчальнікаў (у паркінгу)", "Wiper service position (in Park)");
        add("Сервисный режим дворников доступен только в паркинге (P)", "Сэрвісны рэжым шклоачышчальнікаў даступны толькі ў паркінгу (P)", "Wiper service mode is only available in Park (P)");
        add("Дворники переведены в сервисный режим", "Шклоачышчальнікі пераведзены ў сэрвісны рэжым", "Wipers moved to service position");
        add("Дворники возвращены в обычное положение", "Шклоачышчальнікі вернуты ў звычайнае становішча", "Wipers returned to normal position");
        add("Переключение языка применяется мгновенно ко всем виджетам и настройкам.",
            "Пераключэнне мовы адразу прымяняецца да ўсіх віджэтаў і налад.",
            "Language switches instantly across all widgets and settings.");
        add("Русский", "Русский", "Русский");
        add("Беларуская", "Беларуская", "Беларуская");
        add("English", "English", "English");
        add("Комплектация автомобиля", "Камплектацыя аўтамабіля", "Vehicle Trim");
        add("Комплектация автомобиля (выбирается один раз):", "Камплектацыя аўтамабіля (выбіраецца адзін раз):", "Vehicle trim (selected once):");
        add("Комплектация:", "Камплектацыя:", "Trim:");
        add("Обновления по воздуху (OTA)", "Абнаўленні па паветры (OTA)", "Over-the-Air Updates (OTA)");
        add("Обновления и статус лицензии", "Абнаўленні і статус ліцэнзіі", "Updates & License Status");
        add("Проверить обновления", "Праверыць абнаўленні", "Check for Updates");
        add("Установить обновление", "Усталяваць абнаўленне", "Install Update");
        add("Установлена актуальная версия", "Усталявана актуальная версія", "Up to date");
        add("Установлена последняя версия", "Усталявана апошняя версія", "Latest version installed");
        add("Доступно обновление", "Даступна абнаўленне", "Update Available");
        add("Нажмите «Обновить», чтобы установить новую версию", "Націсніце «Абнавіць», каб усталяваць новую версію", "Tap \"Update\" to install the new version");
        add("Проверка обновлений...", "Праверка абнаўленняў...", "Checking for updates...");
        add("Подготовка к загрузке...", "Падрыхтоўка да загрузкі...", "Preparing download...");
        add("Подготовка пакета обновления (assistapp + modehelper)...", "Падрыхтоўка пакета абнаўлення (assistapp + modehelper)...", "Preparing update package (assistapp + modehelper)...");
        add("Установка обновления (приложение перезапустится)...", "Усталёўка абнаўлення (праграма перазапусціцца)...", "Installing update (app will restart)...");
        add("Установка modehelper.apk...", "Усталёўка modehelper.apk...", "Installing modehelper.apk...");
        add("Установка assistapp.apk (приложение перезапустится)...", "Усталёўка assistapp.apk (праграма перазапусціцца)...", "Installing assistapp.apk (app will restart)...");
        add("Обновление установлено!", "Абнаўленне ўсталявана!", "Update installed!");
        add("Нет ответа от modehelper", "Няма адказу ад modehelper", "No response from modehelper");
        add("Ошибка установки", "Памылка ўсталёўкі", "Installation error");

        // ---- Service Mode (Режим ТО) ----
        add("Режим ТО (скрыть приложение)", "Рэжым ТА (схаваць праграму)", "Service Mode (Hide App)");
        add("Режим ТО (скрыть Smart Geely)", "Рэжым ТА (схаваць Smart Geely)", "Service Mode (Hide Smart Geely)");
        add("Включить режим ТО", "Уключыць рэжым ТА", "Enter Service Mode");
        add("Скрыть приложение (Режим ТО)", "Схаваць праграму (Рэжым ТА)", "Hide App (Service Mode)");
        add("Включить Режим ТО?", "Уключыць Рэжым ТА?", "Enter Service Mode?");
        add("Скрыть сейчас", "Схаваць зараз", "Hide Now");
        add("Полностью скрывает иконку приложения, шторку, градусы климата, звук AVAS, голос и ADB перед визитом к дилеру.\nВернуть обратно: 5 быстрых нажатий кнопки голоса на руле (в P) или кнопка «Выйти из ТО» в админке.",
            "Цалкам хавае іконку праграмы, шторку, градусы клімату, гук AVAS, голас і ADB перад візітам да дылера.\nВярнуць назад: 5 хуткіх націсканняў кнопкі голасу на рулі (у P) або кнопка «Выйсці з ТА» ў адмінцы.",
            "Completely hides the app icon, third-party apps, top bar, climate numbers, AVAS, voice, and ADB before a dealer visit.\nTo restore: press the steering-wheel voice button 5 times in P, or click Exit Service Mode in Admin.");
        add("Smart Geely полностью скроется (иконка, шторка, AVAS, голос и ADB).\n\nЧтобы вернуть приложение после ТО:\n• Офлайн: в режиме P быстро нажмите кнопку голоса на руле 5 раз подряд (за 6 сек).\n• Онлайн: подключите Wi-Fi и нажмите «Выйти из ТО» в админке.",
            "Smart Geely цалкам схаваецца (іконка, шторка, AVAS, голас і ADB).\n\nКаб вярнуць праграму пасля ТА:\n• Афлайн: у рэжыме P хутка націсніце кнопку голасу на рулі 5 разоў запар (за 6 сек).\n• Анлайн: падключыце Wi-Fi і націсніце «Выйсці з ТА» ў адмінцы.",
            "Smart Geely and installed third-party apps will be completely hidden (icon, bar, AVAS, voice, ADB).\n\nTo restore after service:\n• Offline: in Park (P), quickly press the steering-wheel voice button 5 times (within 6s).\n• Online: connect Wi-Fi and click Exit Service Mode in Admin.");

        // ---- Status bar, Home, Overlay ----
        add("Верхняя шторка", "Верхняя шторка", "Top Status Bar");
        add("Интерактивная мини-шторка", "Інтэрактыўная міні-шторка", "Interactive Status Bar Layout");
        add("Нажмите на элемент, затем на другой, чтобы поменять их местами в верхней шторке",
            "Націсніце на элемент, потым на іншы, каб памяняць іх месцамі ў верхняй шторцы",
            "Tap one item, then another, to swap their order in the top status bar");
        add("Температура климата в нижней панели", "Тэмпература клімату ў ніжняй панэлі", "Climate Temperature on Bottom Bar");
        add("Отображение температуры климата", "Адлюстраванне тэмпературы клімату", "Climate Temperature Display");
        add("Градусы", "Градусы", "Degrees");
        add("Градусы (цифры)", "Градусы (лічбы)", "Degrees (numbers)");
        add("Палочки", "Рысачкі", "Bars");
        add("Палочки (штатно)", "Рысачкі (штатна)", "Bars (stock)");
        add("Проценты батареи в шторке", "Працэнты батарэі ў шторцы", "Battery Percentage in Status Bar");
        add("Снаружи", "Збоку", "Outside");
        add("Внутри", "Унутры", "Inside");
        add("Скрыть", "Схаваць", "Hidden");
        add("Службы автомобиля", "Службы аўтамабіля", "Vehicle Services");
        add("Перехватывать кнопку «Главная» (HOME)", "Перахопліваць кнопку «Галоўная» (HOME)", "Intercept Home (HOME) Button");
        add("Выбрать лаунчер в Android", "Выбраць лаўнчар у Android", "Choose Android Launcher");
        add("Включено: нажмите «Выбрать лаунчер», чтобы привязать кнопку «Главная».",
            "Уключана: націсніце «Выбраць лаўнчар», каб прывязаць кнопку «Галоўная».",
            "Enabled: tap \"Choose Android Launcher\" to bind the Home button.");
        add("Выключено: кнопка «Главная» всегда ведёт на штатный экран Geely.",
            "Выключана: кнопка «Галоўная» заўсёды вядзе на штатны экран Geely.",
            "Disabled: the Home button always goes to the stock Geely screen.");
        add("Оверлей в шторке и внизу", "Аверлей у шторцы і ўнізе", "Top & Bottom Bar Overlays");
        add("Заряд и температура сверху", "Зарад і тэмпература зверху", "Battery & Temperature on Top Bar");
        add("Кнопка Wi-Fi в шторке", "Кнопка Wi-Fi у шторцы", "Wi-Fi Button on Top Bar");
        add("Температура климата снизу", "Тэмпература клімату знізу", "Climate Temperature on Bottom Bar");

        // ---- CarPlay ----
        add("Беспроводной CarPlay (без провода)", "Бесправадны CarPlay (без провада)", "Wireless CarPlay (No Cable)");
        add("Подключить CarPlay сейчас", "Падключыць CarPlay зараз", "Connect CarPlay Now");
        add("Включено: автоподключение при пробуждении машины и подключении iPhone по Bluetooth.",
            "Уключана: аўтападключэнне пры абуджэнні машыны і падключэнні iPhone па Bluetooth.",
            "Enabled: auto-connects when the car wakes up and iPhone connects via Bluetooth.");
        add("Включает беспроводной CarPlay (5 ГГц точка доступа + Bonjour-мост). Проводной CarPlay тоже поддерживается.",
            "Уключае бесправадны CarPlay (5 ГГц кропка доступу + Bonjour-мост). Правадны CarPlay таксама падтрымліваецца.",
            "Enables wireless CarPlay (5 GHz hotspot + Bonjour bridge). Wired CarPlay is also supported.");
        add("Устройство для запуска CarPlay", "Прылада для запуску CarPlay", "CarPlay Target Device");
        add("Выберите телефон, на который запускать беспроводной CarPlay (или «Авто» — любой подключённый по Bluetooth).",
            "Выберыце тэлефон, на які запускаць бесправадны CarPlay (або «Аўта» — любы падключаны па Bluetooth).",
            "Select the phone for wireless CarPlay (or \"Auto\" for any connected Bluetooth phone).");
        add("Авто (подключённый по BT)", "Аўта (падключаны па BT)", "Auto (connected via BT)");
        add("Включаем...", "Уключаем...", "Enabling...");
        add("Выключаем...", "Выключаем...", "Disabling...");
        add("Сохраняем устройство...", "Захоўваем прыладу...", "Saving device...");
        add("Подключаем CarPlay...", "Падключаем CarPlay...", "Connecting CarPlay...");

        // ---- Display, Wallpaper & Widget Style ----
        add("Тема оформления", "Тэма афармлення", "Theme");
        add("Авто", "Аўта", "Auto");
        add("Тёмная", "Цёмная", "Dark");
        add("Светлая", "Светлая", "Light");
        add("Тёмная тема", "Цёмная тэма", "Dark Theme");
        add("Светлая тема", "Светлая тэма", "Light Theme");
        add("Толщина шрифта и иконок", "Таўшчыня шрыфту і іконак", "Font & Icon Weight");
        add("Ширина шрифта и линий иконок", "Шырыня шрыфту і ліній іконак", "Font & Icon Stroke Weight");
        add("Aa Толщина", "Aa Таўшчыня", "Aa Weight");
        add("Фон экрана и обои", "Фон экрана і шпалеры", "Background & Wallpaper");
        add("Обои рабочего стола", "Шпалеры працоўнага стала", "Desktop Wallpaper");
        add("Изменить обои", "Змяніць шпалеры", "Change Wallpaper");
        add("Изменить обои (галерея и системные)", "Змяніць шпалеры (галерэя і сістэмныя)", "Change Wallpaper (Gallery & System)");
        add("Выбор обоев", "Выбар шпалер", "Choose Wallpaper");
        add("Выберите обои", "Выберыце шпалеры", "Choose Wallpaper");
        add("Поиск системных и загруженных обоев...", "Пошук сістэмных і загружаных шпалер...", "Searching system and custom wallpapers...");
        add("Загрузка изображения...", "Загрузка выявы...", "Loading image...");
        add("Обои установлены", "Шпалеры ўсталяваны", "Wallpaper applied");
        add("Не удалось прочитать файл", "Не атрымалася прачытаць файл", "Failed to read file");
        add("Мои обои", "Мае шпалеры", "My Wallpapers");
        add("Текущие Geely", "Бягучыя Geely", "Current Geely");
        add("Стандарт", "Стандарт", "Default");
        add("Океан", "Акіян", "Ocean");
        add("Сияние", "Ззянне", "Aurora");
        add("Закат", "Захад", "Sunset");
        add("Затемнение обоев", "Зацямненне шпалер", "Wallpaper Dimming");
        add("Подписи под иконками", "Подпісы пад іконкамі", "Icon Labels");
        add("Показывает короткое название под векторной иконкой на плитках-кнопках (обдув, A/C, обогревы, CarPlay).",
            "Паказвае кароткую назву пад вектарнай іконкай на плітках-кнопках (абдзім, A/C, абагрэвы, CarPlay).",
            "Shows a short label under the vector icon on toggle tiles (airflow, A/C, heaters, CarPlay).");
        add("Секунды на часах", "Секунды на гадзінніку", "Seconds on Clock");
        add("Переключает формат виджета часов между ЧЧ:ММ:СС и ЧЧ:ММ. Цифры используют моноширинное начертание и не смещаются.",
            "Пераключае фармат віджэта гадзінніка паміж ГГ:ХХ:СС і ГГ:ХХ. Лічбы не ссоўваюцца.",
            "Switches the clock format between HH:MM:SS and HH:MM using monospace digits.");
        add("Загрузка обоев с телефона (QR)", "Загрузка шпалер з тэлефона (QR)", "Upload Wallpaper from Phone (QR)");
        add("Отсканируйте QR-код с телефона в той же Wi-Fi сети, чтобы отправить фото на экран машины.",
            "Адскануйце QR-код з тэлефона ў той жа Wi-Fi сетцы, каб адправіць фота на экран машыны.",
            "Scan the QR code from your phone on the same Wi-Fi network to send a photo to the car screen.");
        add("Сохранённые изображения", "Захаваныя выявы", "Saved Images");
        add("Активны пользовательские обои", "Актыўныя карыстальніцкія шпалеры", "Custom wallpaper active");
        add("Галерея недоступна — положите фото в /sdcard/Pictures",
            "Галерэя недаступная — пакладзіце фота ў /sdcard/Pictures",
            "Gallery unavailable — place photos in /sdcard/Pictures");
        add("Пока нет изображений. Отсканируйте QR-код выше или скопируйте фото в /sdcard/Pictures.",
            "Пакуль няма выяў. Адскануйце QR-код вышэй або скапіруйце фота ў /sdcard/Pictures.",
            "No images yet. Scan the QR code above or copy photos to /sdcard/Pictures.");
        add("Загружено с телефона", "Загружана з тэлефона", "Uploaded from phone");
        add("Стиль виджетов · Тёмная тема", "Стыль віджэтаў · Цёмная тэма", "Widget Style · Dark Theme");
        add("Стиль виджетов · Светлая тема", "Стыль віджэтаў · Светлая тэма", "Widget Style · Light Theme");
        add("Тон (RGB)", "Тон (RGB)", "Tint (RGB)");
        add("Графит", "Графіт", "Graphite");
        add("Стекло", "Шкло", "Glass");
        add("Синий", "Сіні", "Blue");
        add("Изумруд", "Смарагд", "Emerald");
        add("Янтарь", "Бурштын", "Amber");
        add("Непрозрачность", "Непразрыстасць", "Opacity");
        add("Скругление углов", "Закругленне вуглоў", "Corner Radius");
        add("Яркость рамки", "Яркасць рамкі", "Border Brightness");
        add("Цвет шрифта и иконок на виджетах", "Колер шрыфту і іконак на віджэтах", "Widget Text & Icon Color");
        add("Белый", "Белы", "White");
        add("Чёрный", "Чорны", "Black");
        add("Прозрачные виджеты (без рамки)", "Празрыстыя віджэты (без рамкі)", "Frameless Widgets");
        add("Часы без подложки (прозрачные)", "Гадзіннік без падкладкі (празрысты)", "Frameless Clock (transparent)");
        add("Заряд без подложки (прозрачный)", "Зарад без падкладкі (празрысты)", "Frameless Battery (transparent)");
        add("Скорость без подложки (прозрачная)", "Хуткасць без падкладкі (празрыстая)", "Frameless Speed (transparent)");
        add("Часы", "Гадзіннік", "Clock");
        add("Заряд", "Зарад", "Battery");
        add("Скорость", "Хуткасць", "Speed");
        add("Размер шрифта часов", "Памер шрыфту гадзінніка", "Clock Font Size");
        add("Подписи на плитках", "Подпісы на плітках", "Tile Labels");
        add("Показывать секунды на часах", "Паказваць секунды на гадзінніку", "Show Seconds on Clock");
        add("Заряд · пример", "Зарад · прыклад", "Battery · Preview");
        add("~215 км · 31.1 кВт·ч", "~215 км · 31.1 кВт·г", "~215 km · 31.1 kWh");

        // ---- Widgets, Pages & Dashboard ----
        add("Настройка виджетов и экранов (сетка 10×5)", "Налада віджэтаў і экранаў (сетка 10×5)", "Widgets & Screens Setup (10×5 grid)");
        add("+ Добавить экран", "+ Дадаць экран", "+ Add Screen");
        add("Виджеты на выбранном экране", "Віджэты на выбраным экране", "Widgets on Selected Screen");
        add("+ Добавить системный виджет Android", "+ Дадаць сістэмны віджэт Android", "+ Add Android System Widget");
        add("Добавить системный виджет Android", "Дадаць сістэмны віджэт Android", "Add Android System Widget");
        add("Системные виджеты Android", "Сістэмныя віджэты Android", "Android System Widgets");
        add("На ГУ не найдено стандартных Android-виджетов.", "На ГУ не знойдзена стандартных Android-віджэтаў.", "No standard Android widgets found on this head unit.");
        add("AppWidgetHost недоступен на этом ГУ", "AppWidgetHost недаступны на гэтым ГУ", "AppWidgetHost is unavailable on this head unit");
        add("Сбросить текущий экран по умолчанию", "Скінуць бягучы экран па змаўчанні", "Reset Current Screen to Default");
        add("Редактирование · свайп вправо добавляет экран", "Рэдагаванне · свайп управа дадае экран", "Editing · Swipe right to add a screen");
        add("Добавить новый экран?", "Дадаць новы экран?", "Add a new screen?");
        add("Нажмите галочку, чтобы создать пустой экран, или свайпните обратно",
            "Націсніце птушку, каб стварыць пусты экран, або свайпніце назад",
            "Tap the checkmark to create an empty screen, or swipe back");
        add("✓  Создать экран", "✓  Стварыць экран", "✓  Create Screen");
        add("Главный", "Галоўны", "Home");
        add("⌂ Главный", "⌂ Галоўны", "⌂ Home");
        add("⌂ Главный экран", "⌂ Галоўны экран", "⌂ Home Screen");
        add("Сделать главным", "Зрабіць галоўным", "Set as Home");
        add("Удалить экран", "Выдаліць экран", "Delete Screen");
        add("Удаление экрана", "Выдаленне экрана", "Delete Screen");
        add("Нельзя удалить единственный экран.", "Нельга выдаліць адзіны экран.", "Cannot delete the only screen.");
        add("Нельзя удалить этот экран, потому что на нём остался последний виджет «Настройки». Сначала добавьте «Настройки» на другой экран.",
            "Нельга выдаліць гэты экран, бо на ім застаўся апошні віджэт «Налады». Спачатку дадайце «Налады» на іншы экран.",
            "Cannot delete this screen because it holds the last Settings widget. Add Settings to another screen first.");
        add("Нельзя удалить последний виджет «Настройки» — иначе не получится открыть настройки. Сначала добавьте «Настройки» на другой экран.",
            "Нельга выдаліць апошні віджэт «Налады» — інакш не атрымаецца адкрыць налады. Спачатку дадайце «Налады» на іншы экран.",
            "Cannot remove the last Settings widget. Add Settings to another screen first.");
        add("Нельзя удалить последний виджет «Настройки» — иначе вы не сможете открыть настройки. Сначала добавьте «Настройки» на другой экран.",
            "Нельга выдаліць апошні віджэт «Налады» — інакш вы не зможаце адкрыць налады. Спачатку дадайце «Налады» на іншы экран.",
            "Cannot remove the last Settings widget. Add Settings to another screen first.");
        add("Пустой экран — нажмите иконку «Настройки», чтобы добавить виджеты",
            "Пусты экран — націсніце іконку «Налады», каб дадаць віджэты",
            "Empty screen — tap Settings to add widgets");
        add("Пустой экран — нажмите иконку настроек или удерживайте фон, чтобы добавить виджеты",
            "Пусты экран — націсніце іконку налад або ўтрымлівайце фон, каб дадаць віджэты",
            "Empty screen — tap Settings or long-press background to add widgets");
        add("Системный виджет недоступен", "Сістэмны віджэт недаступны", "System widget unavailable");
        add("Нет места на экране", "Няма месца на экране", "No Space on Screen");
        add("Нет места на экране — уменьшите виджеты или добавьте новый экран",
            "Няма месца на экране — паменшыце віджэты або дадайце новы экран",
            "No space on screen — resize widgets or add a new screen");
        add("Нет места на экране — удалите или уменьшите один из виджетов",
            "Няма месца на экране — выдаліце або паменшыце адзін з віджэтаў",
            "No space on screen — remove or resize a widget first");
        add("Нет места на текущем экране для этого виджета",
            "Няма месца на бягучым экране для гэтага віджэта",
            "Not enough space on this screen for this widget");

        // ---- Widget catalog names & descriptions ----
        add("Открыть настройки (нельзя удалить)", "Адкрыць налады (нельга выдаліць)", "Open Settings (protected)");
        add("Все приложения ГУ и файловый менеджер", "Усе праграмы ГУ і файлавы менеджар", "All head-unit apps and file manager");
        add("Экран Geely", "Экран Geely", "Geely Home");
        add("Перейти на штатный экран Geely", "Перайсці на штатны экран Geely", "Switch to stock Geely home screen");
        add("Заряд батареи и реальный прогноз пробега", "Зарад батарэі і рэальны прагноз прабегу", "Battery SoC and real-world range forecast");
        add("Пробег и расход за сутки с кнопкой сброса", "Прабег і расход за суткі з кнопкай скіду", "Daily distance and consumption with reset");
        add("Текущая скорость автомобиля (км/ч)", "Бягучая хуткасць аўтамабіля (км/г)", "Current vehicle speed (km/h)");
        add("Текущее время, день недели и дата", "Бягучы час, дзень тыдня і дата", "Current time, weekday and date");
        add("Подогрев сидений", "Падагрэў сядзенняў", "Seat Heating");
        add("Подогрев сидений: уровни 0..3", "Падагрэў сядзенняў: узроўні 0..3", "Seat heating: levels 0..3");
        add("Включение и выключение климата", "Уключэнне і выключэнне клімату", "Climate control on/off");
        add("Поток воздуха", "Паток паветра", "Airflow");
        add("Поток", "Паток", "Airflow");
        add("Направление обдува", "Напрамак абдзіму", "Airflow Direction");
        add("Направление обдува: лицо, ноги, стекло", "Напрамак абдзіму: твар, ногі, шкло", "Airflow direction: face, feet, windshield");
        add("Включение и выключение кондиционера", "Уключэнне і выключэнне кандыцыянера", "Air conditioning on/off");
        add("Лобовое", "Лабавое", "Windshield");
        add("Максимальный обдув переднего стекла", "Максімальны абдзім пярэдняга шкла", "Maximum front windshield defrost");
        add("Обогрев заднего стекла", "Абагрэў задняга шкла", "Rear window defogger");
        add("Электроподогрев переднего стекла", "Электрападагрэў пярэдняга шкла", "Electric front windshield heater");
        add("Обогрев руля", "Абагрэў руля", "Steering wheel heater");
        add("ECO, Комфорт или Спорт", "ECO, Камфорт або Спорт", "ECO, Comfort, or Sport");
        add("Слабая, средняя или сильная рекуперация", "Слабая, сярэдняя або моцная рэкуперацыя", "Low, Medium, or High regen");
        add("Быстрый переход в Apple CarPlay", "Хуткі пераход у Apple CarPlay", "Quick launch Apple CarPlay");
        add("Обложка, трек и управление воспроизведением", "Вокладка, трэк і кіраванне прайграваннем", "Album art, track info and playback controls");
        add("Голосовое управление (офлайн Vosk)", "Галасавое кіраванне (афлайн Vosk)", "Offline voice control (Vosk)");
        add("Перед. багажник", "Пярэд. багажнік", "Frunk");
        add("Открыть передний багажник (в паркинге)", "Адкрыць пярэдні багажнік (у паркінгу)", "Open front trunk (in Park)");
        add("Задн. багажник", "Задн. багажнік", "Trunk");
        add("Открыть задний багажник (в паркинге)", "Адкрыць задні багажнік (у паркінгу)", "Open rear trunk (in Park)");
        add("Открытие багажника доступно только в P", "Адкрыццё багажніка даступна толькі ў P", "Trunk release is only available in Park (P)");
        add("Замок", "Замок", "Lock");
        add("Статус замков дверей (только чтение)", "Статус замкоў дзвярэй (толькі чытанне)", "Door lock status (read-only)");
        add("Двери", "Дзверы", "Doors");
        add("Закрыты", "Зачынены", "Locked");
        add("Открыты", "Адчынены", "Unlocked");
        add("Действия", "Дзеянні", "Actions");
        add("Быстрые действия", "Хуткія дзеянні", "Quick Actions");
        add("Шторка: --", "Шторка: --", "Top bar: --");
        add("Wi-Fi: выкл", "Wi-Fi: выкл", "Wi-Fi: off");
        add("Wi-Fi: не подкл.", "Wi-Fi: не падкл.", "Wi-Fi: disconnected");
        add("Вод.", "Кір.", "Drv.");
        add("Пасс.", "Пас.", "Pass.");
        add("Водитель", "Кіроўца", "Driver");
        add("Пассажир", "Пасажыр", "Passenger");
        add("Выкл", "Выкл", "Off");
        add("Вкл", "Укл", "On");
        add("выкл", "выкл", "off");
        add("вкл", "укл", "on");
        add("Заднее", "Задняе", "Rear");
        add("Руль", "Руль", "Wheel");
        add("Обогрев лоб.", "Абагрэў лаб.", "Windshield");
        add("Обдув лоб.", "Абдуў лаб.", "Defrost");
        add("Обдув", "Абдуў", "Airflow");
        add("Кондиционер", "Кандыцыянер", "A/C");
        add("Рекуперация", "Рэкуперацыя", "Regen");
        add("Рекуп.", "Рэкуп.", "Regen");
        add("Режим езды", "Рэжым язды", "Drive Mode");
        add("Режим", "Рэжым", "Mode");
        add("Слабая", "Слабая", "Low");
        add("Слаб.", "Слаб.", "Low");
        add("Средняя", "Сярэдняя", "Medium");
        add("Сред.", "Сяр.", "Med");
        add("Сильная", "Моцная", "High");
        add("Сильн.", "Моцн.", "High");
        add("Комфорт", "Камфорт", "Comfort");
        add("Комф.", "Камф.", "Comf.");
        add("Спорт", "Спорт", "Sport");
        add("Эко", "Эка", "Eco");
        add("Лицо", "Твар", "Face");
        add("Л+Н", "Т+Н", "F+F");
        add("Лицо+ноги", "Твар+ногі", "Face+Feet");
        add("Ноги", "Ногі", "Feet");
        add("С+Н", "Ш+Н", "W+F");
        add("Стекло+ноги", "Шкло+ногі", "Wind.+Feet");
        add("Стекло", "Шкло", "Windshield");
        add("Передний", "Пярэдні", "Frunk");
        add("Багажник", "Багажнік", "Trunk");
        add("Голос", "Голас", "Voice");
        add("Музыка", "Музыка", "Music");
        add("Суточный пробег", "Сутачны прабег", "Daily Trip");
        add("За сутки", "За суткі", "Daily Trip");
        add("км", "км", "km");
        add("км/ч", "км/г", "km/h");
        add("кВт·ч", "кВт·г", "kWh");
        add("кВт·ч/100 км", "кВт·г/100 км", "kWh/100 km");
        add("~-- км", "~-- км", "~-- km");
        add("-- км", "-- км", "-- km");
        add("Расход: --", "Расход: --", "Cons.: --");
        add("Расход: -- кВт·ч/100 км", "Расход: -- кВт·г/100 км", "Cons.: -- kWh/100 km");
        add("Потрачено: -- кВт·ч", "Патрачана: -- кВт·г", "Used: -- kWh");
        add("Одометр: -- км", "Адометр: -- км", "Odometer: -- km");
        add("По погоде и климату", "Па надвор'і і клімаце", "By weather & climate");
        add("⚡ Зарядка", "⚡ Зарадка", "⚡ Charging");
        add("Нет трека", "Няма трэка", "No Track");
        add("Нет воспроизведения", "Няма прайгравання", "Not Playing");
        add("Воспроизведение", "Прайграванне", "Playing");
        add("Пауза", "Паўза", "Paused");
        add("Источник звука", "Крыніца гуку", "Audio Source");
        add("Выберите источник воспроизведения на ГУ", "Выберыце крыніцу прайгравання на ГУ", "Select audio source on head unit");
        add("Bluetooth музыка", "Bluetooth музыка", "Bluetooth Music");
        add("USB / Флешка", "USB / Флэшка", "USB / Flash Drive");
        add("Радио (FM)", "Радыё (FM)", "FM Radio");
        add("Штатный источник не найден — откройте через «Приложения»",
            "Штатная крыніца не знойдзена — адкрыйце праз «Праграмы»",
            "Stock media app not found — open via Apps");

        // ---- Sounds ----
        add("Превышение скорости", "Перавышэнне хуткасці", "Speed Limit Alert");
        add("Оповещение о превышении скорости", "Апавяшчэнне аб перавышэнні хуткасці", "Speed Limit Alert");
        add("При превышении порога сверху на 2 секунды всплывает баннер с крестиком и звуковым сигналом (работает поверх CarPlay и всех приложений). После срабатывания включается кулдаун.",
            "Пры перавышэнні парога зверху на 2 секунды з'яўляецца банер з крыжыкам і гукавым сігналам (працуе паверх CarPlay і ўсіх праграм). Пасля спрацоўвання ўключаецца паўза.",
            "When exceeding the limit, a 2-second dismissible alert banner with sound appears over CarPlay and all apps, followed by a cooldown.");
        add("Порог скорости", "Парог хуткасці", "Speed Threshold");
        add("Пауза между оповещениями", "Паўза паміж апавяшчэннямі", "Alert Cooldown");
        add("Кулдаун между оповещениями", "Паўза паміж апавяшчэннямі", "Alert Cooldown");
        add("Звук оповещения", "Гук апавяшчэння", "Alert Sound");
        add("Без звука", "Без гуку", "Mute");
        add("Динь-дон", "Дзінь-дон", "Chime");
        add("Мягкий", "Мяккі", "Soft");
        add("Двойной", "Падвойны", "Double");
        add("Свой", "Свой", "Custom");
        add("Удалить свой звук", "Выдаліць свой гук", "Remove Custom Sound");
        add("Проверить оповещение", "Праверыць апавяшчэнне", "Test Alert");
        add("Громкость AVAS", "Гучнасць AVAS", "AVAS Volume");
        add("Свой звук движения AVAS (внешний динамик)", "Свой гук руху AVAS (знешні дынамік)", "Custom AVAS Driving Sound (Exterior)");
        add("Свой звук AVAS при движении (1–30 км/ч)", "Свой гук AVAS пры руху (1–30 км/г)", "Custom AVAS Sound While Driving (1–30 km/h)");
        add("При включении штатный AVAS приглушается, а при движении в D/R на скорости 1–30 км/ч на внешний динамик (bus6_avas_out) циклично выводится загруженный звук. Используйте только безопасный для пешеходов звук.",
            "Пры ўключэнні штатны AVAS прыглушаецца, а пры руху ў D/R на хуткасці 1–30 км/г на знешні дынамік (bus6_avas_out) цыклічна выводзіцца загружаны гук. Выкарыстоўвайце толькі бяспечны для пешаходаў гук.",
            "Mutes stock AVAS and loops your custom audio on the exterior speaker (bus6_avas_out) at 1–30 km/h in D/R. Use a pedestrian-safe sound.");
        add("Файл AVAS не загружен", "Файл AVAS не загружаны", "No AVAS file uploaded");
        add("Файл AVAS не загружен — отсканируйте QR ниже", "Файл AVAS не загружаны — адскануйце QR ніжэй", "No AVAS file — scan QR below");
        add("Проверить AVAS (снаружи)", "Праверыць AVAS (звонку)", "Test AVAS (Exterior)");
        add("Удалить AVAS", "Выдаліць AVAS", "Remove AVAS");
        add("Звук закрытия авто (внешний динамик)", "Гук закрыцця аўто (знешні дынамік)", "Car Lock Sound (Exterior)");
        add("Проигрывать звук при закрытии замков", "Прайграваць гук пры закрыцці замкоў", "Play Sound on Lock");
        add("При запирании дверей на внешний динамик (bus6_avas_out) проигрывается загруженный аудиофайл.",
            "Пры замыканні дзвярэй на знешні дынамік (bus6_avas_out) прайграецца загружаны аўдыяфайл.",
            "Plays your custom audio file on the exterior speaker (bus6_avas_out) when locking the car.");
        add("Файл закрытия не загружен", "Файл закрыцця не загружаны", "No lock sound uploaded");
        add("Файл закрытия не загружен — отсканируйте QR ниже", "Файл закрыцця не загружаны — адскануйце QR ніжэй", "No lock sound — scan QR below");
        add("Проверить закрытие (снаружи)", "Праверыць закрыццё (звонку)", "Test Lock Sound (Exterior)");
        add("Удалить звук", "Выдаліць гук", "Remove Sound");
        add("Дверь и мультимедиа", "Дзверы і мультымедыя", "Door & Media");
        add("Пауза музыки при открытии водительской двери", "Паўза музыкі пры адкрыцці дзвярэй кіроўцы", "Pause Music When Driver Door Opens");
        add("Пауза музыки при открытии двери водителя", "Паўза музыкі пры адкрыцці дзвярэй кіроўцы", "Pause Music on Driver Door Open");
        add("При открытии водительской двери музыка автоматически ставится на паузу, а после закрытия двери — возобновляется (только если она играла до открытия).",
            "Пры адкрыцці дзвярэй кіроўцы музыка аўтаматычна ставіцца на паўзу, а пасля закрыцця дзвярэй — аднаўляецца (толькі калі яна грала да адкрыцця).",
            "Automatically pauses music when the driver door opens and resumes after closing (only if it was playing).");
        add("Загрузить звуки с телефона (QR)", "Загрузіць гукі з тэлефона (QR)", "Upload Sounds from Phone (QR)");
        add("Скорость, AVAS и закрытие авто — на одной странице", "Хуткасць, AVAS і закрыццё аўто — на адной старонцы", "Speed alert, AVAS and lock sound — all on one page");
        add("Подключите авто к Wi-Fi / точке доступа телефона", "Падключыце аўто да Wi-Fi / кропкі доступу тэлефона", "Connect the car to Wi-Fi or your phone hotspot");
        add("Форматы: .mp3, .wav, .ogg, .m4a (до 3 МБ)", "Фарматы: .mp3, .wav, .ogg, .m4a (да 3 МБ)", "Formats: .mp3, .wav, .ogg, .m4a (up to 3 MB)");
        add("Звук удалён", "Гук выдалены", "Sound removed");
        add("Не удалось сохранить файл", "Не атрымалася захаваць файл", "Failed to save file");

        // ---- License / Access Gate ----
        add("Ожидание активации", "Чаканне актывацыі", "Waiting for Activation");
        add("Доступ ограничен", "Доступ абмежаваны", "Access Restricted");
        add("Подключите автомобиль к интернету и свяжитесь с администратором для активации.",
            "Падключыце аўтамабіль да інтэрнэту і звяжыцеся з адміністратарам для актывацыі.",
            "Connect the vehicle to the internet and contact the administrator for activation.");
        add("Доступ к приложению ограничен. Пожалуйста, свяжитесь с администратором для разблокировки.",
            "Доступ да праграмы абмежаваны. Калі ласка, звяжыцеся з адміністратарам для разблакіроўкі.",
            "Access to the app is restricted. Please contact the administrator to unlock.");
        add("Автомобиль регистрируется. Подключите машину к Wi-Fi и свяжитесь с администратором для подтверждения.",
            "Аўтамабіль рэгіструецца. Падключыце машыну да Wi-Fi і звяжыцеся з адміністратарам для пацвярджэння.",
            "Vehicle is registering. Connect to Wi-Fi and contact the administrator for approval.");
        add("VIN: определение...", "VIN: вызначэнне...", "VIN: detecting...");
        add("Проверить доступ", "Праверыць доступ", "Check Access");
        add("Связь с сервером...", "Сувязь з серверам...", "Connecting to server...");

        // ---- App Store ----
        add("Витрина приложений", "Вітрына праграм", "App Store");
        add("Загрузка каталога...", "Загрузка каталога...", "Loading catalog...");
        add("Нет связи с сервером витрины", "Няма сувязі з серверам вітрыны", "Cannot reach App Store server");
        add("Повторить", "Паўтарыць", "Retry");
        add("Обновить список", "Абнавіць спіс", "Refresh");
        add("APK ещё не загружен в админке", "APK яшчэ не загружаны ў адмінцы", "APK not uploaded in Admin yet");
        add("Скачивание...", "Спампоўванне...", "Downloading...");
        add("Установка...", "Усталёўка...", "Installing...");
        add("Удаление...", "Выдаленне...", "Uninstalling...");
        add("Удалить приложение?", "Выдаліць праграму?", "Uninstall app?");
        add("Приложение установлено!", "Праграма ўсталявана!", "App installed!");
        add("Приложение удалено", "Праграма выдалена", "App uninstalled");
        add("Каталог пуст", "Каталог пусты", "Catalog is empty");
        add("Видео", "Відэа", "Video");
        add("Мультимедиа", "Мультымедыя", "Multimedia");
        add("Навигация", "Навігацыя", "Navigation");

        // ---- Apps, Task Manager & File Manager ----
        add("Все приложения", "Усе праграмы", "All Apps");
        add("Загрузка установленных приложений...", "Загрузка ўсталяваных праграм...", "Loading installed apps...");
        add("Проводник", "Праваднік", "File Manager");
        add("Файловый менеджер", "Файлавы менеджар", "File Manager");
        add("Диспетчер задач", "Дыспетчар задач", "Task Manager");
        add("Закрыть все", "Закрыць усе", "Close All");
        add("Загрузка процессов...", "Загрузка працэсаў...", "Loading processes...");
        add("Свободно ОЗУ", "Вольна АЗП", "Free RAM");
        add("Запущено сторонних приложений", "Запушчана старонніх праграм", "Running third-party apps");
        add("Нет запущенных сторонних приложений", "Няма запушчаных старонніх праграм", "No running third-party apps");
        add("Служба modehelper недоступна", "Служба modehelper недаступная", "modehelper service unavailable");
        add("Добавить файл", "Дадаць файл", "Add File");
        add("+ Добавить файл (QR)", "+ Дадаць файл (QR)", "+ Add File (QR)");
        add("+ Папка", "+ Тэчка", "+ Folder");
        add("← Вверх", "← Уверх", "← Up");
        add("Запись разрешена", "Запіс дазволены", "Writable");
        add("Только чтение", "Толькі чытанне", "Read-only");
        add("Разрешить доступ к памяти ГУ (/sdcard)", "Дазволіць доступ да памяці ГУ (/sdcard)", "Grant Storage Access (/sdcard)");
        add("Папка пуста", "Тэчка пустая", "Folder is empty");
        add("Папка пуста. Нажмите «+ Добавить файл (QR)», чтобы загрузить файлы с телефона.",
            "Тэчка пустая. Націсніце «+ Дадаць файл (QR)», каб загрузіць файлы з тэлефона.",
            "Folder is empty. Tap \"+ Add File (QR)\" to upload files from your phone.");
        add("Корень", "Корань", "Root");
        add("Обои (App)", "Шпалеры (App)", "Wallpapers (App)");
        add("Обои приложения", "Шпалеры праграмы", "App Wallpapers");
        add("Название папки", "Назва тэчкі", "Folder name");
        add("Новая папка", "Новая тэчка", "New Folder");
        add("Не удалось создать папку", "Не атрымалася стварыць тэчку", "Failed to create folder");
        add("В эту папку нельзя безопасно записывать файлы", "У гэтую тэчку нельга бяспечна запісваць файлы", "Cannot safely write files to this folder");
        add("Установить как обои", "Усталяваць як шпалеры", "Set as Wallpaper");
        add("Не удалось удалить файл", "Не атрымалася выдаліць файл", "Failed to delete file");
        add("Добавить файл по QR-коду", "Дадаць файл па QR-кодзе", "Add File via QR Code");
        add("Запуск сервера...", "Запуск сервера...", "Starting server...");
        add("Отсканируйте QR с телефона в той же Wi-Fi сети", "Адскануйце QR з тэлефона ў той жа Wi-Fi сетцы", "Scan QR from your phone on the same Wi-Fi network");
        add("Нет Wi-Fi подключения", "Няма Wi-Fi падключэння", "No Wi-Fi connection");
        add("Не удалось запустить локальный сервер", "Не атрымалася запусціць лакальны сервер", "Failed to start local server");

        // ---- Wi-Fi & Seat Activities ----
        add("Нет связи с ModeHelper", "Няма сувязі з ModeHelper", "No connection to ModeHelper");
        add("Wi-Fi выключен", "Wi-Fi выключаны", "Wi-Fi is off");
        add("Включён, сеть не выбрана", "Уключаны, сетка не выбрана", "On, no network selected");
        add("Включаем Wi-Fi...", "Уключаем Wi-Fi...", "Turning Wi-Fi on...");
        add("Выключаем Wi-Fi...", "Выключаем Wi-Fi...", "Turning Wi-Fi off...");
        add("Подключение запущено...", "Падключэнне запушчана...", "Connecting...");
        add("Включите Wi-Fi тумблером справа вверху, чтобы выбрать сеть.", "Уключыце Wi-Fi тумблерам справа ўверсе, каб выбраць сетку.", "Turn on Wi-Fi at the top right to choose a network.");
        add("Сети пока не найдены — нажмите «Обновить».", "Сеткі пакуль не знойдзены — націсніце «Абнавіць».", "No networks found yet — tap Refresh.");
        add("Подключено", "Падключана", "Connected");
        add("Сохранена · защищена", "Захавана · абаронена", "Saved · secured");
        add("Сохранена · открытая", "Захавана · адкрытая", "Saved · open");
        add("Корпоративная (802.1X)", "Карпаратыўная (802.1X)", "Enterprise (802.1X)");
        add("Защищена паролем", "Абаронена паролем", "Password protected");
        add("Открытая сеть", "Адкрытая сетка", "Open network");
        add("Забыть сеть", "Забыць сетку", "Forget Network");
        add("Забыть сеть?", "Забыць сетку?", "Forget network?");
        add("Корпоративные сети (802.1X) настраиваются в системных настройках.", "Карпаратыўныя сеткі (802.1X) наладжваюцца ў сістэмных наладах.", "Enterprise (802.1X) networks are configured in system settings.");
        add("Пароль Wi-Fi", "Пароль Wi-Fi", "Wi-Fi Password");
        add("Показать пароль", "Паказаць пароль", "Show password");
        add("Подключиться", "Падключыцца", "Connect");
        add("Загрузка...", "Загрузка...", "Loading...");
        add("Сканируем сети...", "Скануем сеткі...", "Scanning networks...");
        add("Нет связи с помощником: он установлен и запущен?", "Няма сувязі з памочнікам: ён усталяваны і запушчаны?", "No connection to helper: is it installed and running?");
        add("Связь с машиной есть", "Сувязь з машынай ёсць", "Connected to vehicle");
        add("Машина не отвечает", "Машына не адказвае", "Vehicle not responding");
        add("Включать при посадке", "Уключаць пры пасадцы", "Enable when seated");
        add("Адаптивный режим", "Адаптыўны рэжым", "Adaptive mode");
        add("Постоянный уровень", "Пастаянны ўзровень", "Fixed level");
        add("Слабый", "Слабы", "Low");
        add("Средний", "Сярэдні", "Medium");
        add("Сильный", "Моцны", "High");
        add("Присутствие определяется по ремню", "Прысутнасць вызначаецца па рамяні", "Occupancy detected by seatbelt");
        add("Присутствие определяется по двери (экспериментально)", "Прысутнасць вызначаецца па дзвярах (эксперыментальна)", "Occupancy detected by door (experimental)");
        add("Контрольная сумма SHA-256 не совпала", "Кантрольная сума SHA-256 не супала", "SHA-256 checksum mismatch");

        // ---- Ordered phrase replacements for dynamic / parameterized strings ----
        addPart("· нажмите на плитку, чтобы применить", "· націсніце на плітку, каб прымяніць", "· tap a tile to apply");
        addPart("· нажмите, чтобы добавить на текущий экран", "· націсніце, каб дадаць на бягучы экран", "· tap to add to current screen");
        addPart(") · редактируется Экран ", ") · рэдагуецца Экран ", ") · editing Screen ");
        addPart("Установлено приложений: ", "Усталявана праграм: ", "Installed apps: ");
        addPart("Доступно обоев: ", "Даступна шпалер: ", "Wallpapers available: ");
        addPart("Найдено виджетов: ", "Знойдзена віджэтаў: ", "Widgets found: ");
        addPart("Доступно обновление v", "Даступна абнаўленне v", "Update available v");
        addPart("Доступна версия v", "Даступна версія v", "Version available v");
        addPart("Не удалось проверить обновления: ", "Не атрымалася праверыць абнаўленні: ", "Update check failed: ");
        addPart("Не удалось привязать виджет: ", "Не атрымалася прывязаць віджэт: ", "Failed to bind widget: ");
        addPart("Не удалось запустить ", "Не атрымалася запусціць ", "Failed to launch ");
        addPart("Не удалось открыть ", "Не атрымалася адкрыць ", "Failed to open ");
        addPart("Не удалось удалить ", "Не атрымалася выдаліць ", "Failed to delete ");
        addPart(" (нет прав на запись)", " (няма правоў на запіс)", " (no write permission)");
        addPart("Скачивание assistapp.apk: ", "Спампоўванне assistapp.apk: ", "Downloading assistapp.apk: ");
        addPart("Скачивание modehelper.apk: ", "Спампоўванне modehelper.apk: ", "Downloading modehelper.apk: ");
        addPart("Сбой обновления: ", "Збой абнаўлення: ", "Update failed: ");
        addPart("Нет связи с сервером (", "Няма сувязі з серверам (", "Cannot reach server (");
        addPart("Статус обновлён: ", "Статус абноўлены: ", "Status updated: ");
        addPart("Отсканируйте QR или откройте: ", "Адскануйце QR або адкрыйце: ", "Scan QR or open: ");
        addPart("Ширина шрифта и иконок · ", "Шырыня шрыфту і іконак · ", "Font & icon weight · ");
        addPart("Размер шрифта часов · ", "Памер шрыфту гадзінніка · ", "Clock font size · ");
        addPart("Непрозрачность · ", "Непразрыстасць · ", "Opacity · ");
        addPart("Скругление углов · ", "Закругленне вуглоў · ", "Corner radius · ");
        addPart("Яркость рамки · ", "Яркасць рамкі · ", "Border brightness · ");
        addPart("Громкость AVAS · ", "Гучнасць AVAS · ", "AVAS volume · ");
        addPart("Порог скорости: ", "Парог хуткасці: ", "Speed limit: ");
        addPart("Стиль виджетов · ", "Стыль віджэтаў · ", "Widget Style · ");
        addPart("Загружен файл: ", "Загружаны файл: ", "Uploaded file: ");
        addPart("Загружен: ", "Загружаны: ", "Uploaded: ");
        addPart("Загружено: ", "Загружана: ", "Uploaded: ");
        addPart("Установлены обои: ", "Усталяваны шпалеры: ", "Wallpaper set: ");
        addPart("Применяю обои: ", "Прымяняю шпалеры: ", "Applying wallpaper: ");
        addPart("Применение ", "Прымяненне ", "Applying ");
        addPart("Удалён файл: ", "Выдалены файл: ", "Deleted file: ");
        addPart("Удалено: ", "Выдалена: ", "Deleted: ");
        addPart("Папка · элементов: ", "Тэчка · элементаў: ", "Folder · items: ");
        addPart("Папка: ", "Тэчка: ", "Folder: ");
        addPart("Размер: ", "Памер: ", "Size: ");
        addPart("\nПуть: ", "\nШлях: ", "\nPath: ");
        addPart("  ·  Доступ: ", "  ·  Доступ: ", "  ·  Access: ");
        addPart("\nВерсия: ", "\nВерсія: ", "\nVersion: ");
        addPart("По поездкам (", "Па паездках (", "From trips (");
        addPart("Потрачено: ", "Патрачана: ", "Used: ");
        addPart("Одометр: ", "Адометр: ", "Odometer: ");
        addPart("Шторка: ", "Шторка: ", "Top bar: ");
        addPart("Статус: ", "Статус: ", "Status: ");
        addPart("Ошибка: ", "Памылка: ", "Error: ");
        addPart("Ошибка загрузки: HTTP ", "Памылка загрузкі: HTTP ", "Download error: HTTP ");
        addPart("Ошибка скачивания: ", "Памылка спампоўвання: ", "Download error: ");
        addPart("Экраны (", "Экраны (", "Screens (");
        addPart(" из ", " з ", " of ");
        addPart(" (Главный)", " (Галоўны)", " (Home)");
        addPart("Экран ", "Экран ", "Screen ");
        addPart("Подключено: ", "Падключана: ", "Connected: ");
        addPart("Подключаемся к ", "Падключаемся да ", "Connecting to ");
        addPart("Подключение к «", "Падключэнне да «", "Connect to \"");
        addPart("Удалить сохранённый пароль для «", "Выдаліць захаваны пароль для «", "Delete saved password for \"");
        addPart("Удаляем сеть ", "Выдаляем сетку ", "Forgetting network ");
        addPart("Введите пароль для ", "Увядзіце пароль для ", "Enter password for ");
        addPart("  •  Подключён", "  •  Падключаны", "  •  Connected");
        addPart("  •  Не подключён", "  •  Не падключаны", "  •  Disconnected");
        addPart("Добавлено в компактном размере (", "Дададзена ў кампактным памеры (", "Added in compact size (");
        addPart("На текущем экране недостаточно свободных ячеек для виджета «", "На бягучым экране недастаткова свабодных ячэек для віджэта «", "Not enough free cells on this screen for widget \"");
        addPart("». Уменьшите/удалите другой виджет или добавьте новый экран.", "». Паменшыце/выдаліце іншы віджэт або дадайце новы экран.", "\". Resize/remove another widget or add a new screen.");
        addPart(" кВт·ч/100 км", " кВт·г/100 км", " kWh/100 km");
        addPart(" /100км", " /100км", " /100km");
        addPart(" кВт·ч", " кВт·г", " kWh");
        addPart(" кВт", " кВт", " kW");
        addPart(" км/ч", " км/г", " km/h");
        addPart(" км", " км", " km");
        addPart(" сек", " сек", " s");
        addPart(" МБ", " МБ", " MB");
        addPart(" КБ", " КБ", " KB");
        addPart(" Б", " Б", " B");
    }

    private static void add(String ru, String be, String en) {
        BE.put(ru, be);
        EN.put(ru, en);
    }

    private static void addPart(String ru, String be, String en) {
        BE_PARTS.put(ru, be);
        EN_PARTS.put(ru, en);
    }

    private Strings() { }

    static void load(SharedPreferences prefs) {
        String v = prefs.getString(KEY_LANG, "ru");
        lang = ("be".equals(v) || "en".equals(v)) ? v : "ru";
    }

    static void setLang(SharedPreferences prefs, String code) {
        lang = ("be".equals(code) || "en".equals(code)) ? code : "ru";
        prefs.edit().putString(KEY_LANG, lang).apply();
    }

    static String tr(String ru) {
        if (ru == null || ru.isEmpty() || "ru".equals(lang)) return ru;
        Map<String, String> map = "be".equals(lang) ? BE : EN;
        String exact = map.get(ru);
        if (exact != null) return exact;

        // Dynamic / composite phrase fallback
        Map<String, String> parts = "be".equals(lang) ? BE_PARTS : EN_PARTS;
        String res = ru;
        for (Map.Entry<String, String> e : parts.entrySet()) {
            if (res.contains(e.getKey())) {
                res = res.replace(e.getKey(), e.getValue());
            }
        }
        return res;
    }

    /** Recursively translates any TextView / Button / Switch / CheckBox inside a view hierarchy. */
    static void translateTree(View root) {
        if (root == null || "ru".equals(lang)) return;
        if (root instanceof TextView) {
            TextView tv = (TextView) root;
            CharSequence cs = tv.getText();
            if (cs != null && cs.length() > 0) {
                String orig = cs.toString();
                String t = tr(orig);
                if (!t.equals(orig)) tv.setText(t);
            }
            CharSequence hint = tv.getHint();
            if (hint != null && hint.length() > 0) {
                String origH = hint.toString();
                String th = tr(origH);
                if (!th.equals(origH)) tv.setHint(th);
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                translateTree(vg.getChildAt(i));
            }
        }
    }

    static String fmt(String ruPattern, Object... args) {
        return String.format(Locale.US, tr(ruPattern), args);
    }

    static String weekdayShort(int calDayOfWeek) {
        if ("en".equals(lang)) {
            switch (calDayOfWeek) {
                case 1: return "Sun";
                case 2: return "Mon";
                case 3: return "Tue";
                case 4: return "Wed";
                case 5: return "Thu";
                case 6: return "Fri";
                default: return "Sat";
            }
        }
        if ("be".equals(lang)) {
            switch (calDayOfWeek) {
                case 1: return "Нд";
                case 2: return "Пн";
                case 3: return "Аў";
                case 4: return "Ср";
                case 5: return "Чц";
                case 6: return "Пт";
                default: return "Сб";
            }
        }
        switch (calDayOfWeek) {
            case 1: return "Вс";
            case 2: return "Пн";
            case 3: return "Вт";
            case 4: return "Ср";
            case 5: return "Чт";
            case 6: return "Пт";
            default: return "Сб";
        }
    }

    static String monthGenitive(int calMonth0) {
        if ("en".equals(lang)) {
            String[] m = {"January","February","March","April","May","June",
                          "July","August","September","October","November","December"};
            return m[Math.max(0, Math.min(11, calMonth0))];
        }
        if ("be".equals(lang)) {
            String[] m = {"студзеня","лютага","сакавіка","красавіка","мая","чэрвеня",
                          "ліпеня","жніўня","верасня","кастрычніка","лістапада","снежня"};
            return m[Math.max(0, Math.min(11, calMonth0))];
        }
        String[] m = {"января","февраля","марта","апреля","мая","июня",
                      "июля","августа","сентября","октября","ноября","декабря"};
        return m[Math.max(0, Math.min(11, calMonth0))];
    }

    static String trainingLabel(int learnedKm) {
        if ("en".equals(lang)) return "Learning: " + learnedKm + " km";
        if ("be".equals(lang)) return "Навучанне: " + learnedKm + " км";
        return "Обучение: " + learnedKm + " км";
    }

    static String levelLabel(int lvl) {
        if (lvl <= 0) return tr("Выкл");
        if ("en".equals(lang)) return "Lvl " + lvl;
        if ("be".equals(lang)) return "узр. " + lvl;
        return "ур. " + lvl;
    }

    static String speedExceededText(int speedKmh, int limitKmh) {
        if ("en".equals(lang)) return "Speed limit exceeded (" + speedKmh + " / " + limitKmh + " km/h)";
        if ("be".equals(lang)) return "Перавышэнне хуткасці (" + speedKmh + " / " + limitKmh + " км/г)";
        return "Превышение скорости (" + speedKmh + " / " + limitKmh + " км/ч)";
    }
}
