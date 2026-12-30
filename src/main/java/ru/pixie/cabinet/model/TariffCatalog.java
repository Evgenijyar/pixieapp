package ru.pixie.cabinet.model;

import java.util.List;
import java.util.Locale;

public final class TariffCatalog {

    public static final String TEST_MODE_FREE_UNTIL = "1 февраля 2027 года";
    public static final String SUPPORT_TELEGRAM_HANDLE = "lowanger";
    public static final String SUPPORT_TELEGRAM_URL = "https://t.me/lowanger";

    public record TariffPlan(
            String code,
            String nameRu,
            String tagline,
            int priceRubMonth,
            int competitorsLimit,
            int servicesLimit,
            int refreshIntervalDays,
            int historyDays,
            int forecastDays,
            boolean realtimeAlerts,
            boolean csvExportEnabled,
            String reportCadence,
            String mascotAsset,
            List<String> features,
            boolean popular
    ) {}

    public record AddonOption(
            String key,
            String label,
            int priceRub,
            String billingLabel
    ) {}

    public record AddonItem(
            String code,
            String group,
            String title,
            String subtitle,
            int priceRub,
            String billingLabel,
            boolean availableNow,
            String iconKey,
            List<AddonOption> options,
            boolean requiresSalonPick
    ) {}

    public record IncludedHelper(
            String code,
            String title,
            String subtitle,
            String availabilityLabel,
            List<String> includedInTariffs,
            String iconKey
    ) {}

    public static final List<TariffPlan> PLANS = List.of(
            new TariffPlan(
                    "pulse",
                    "Пульс",
                    "Видеть, что происходит у салонов рядом",
                    470,
                    3,
                    5,
                    14,
                    0,
                    5,
                    false,
                    false,
                    "1 раз в 2 недели",
                    "/assets/pixie/pixie_tier1_intern.png",
                    List.of(
                            "Отчёт и обновление данных раз в 2 недели по 3 конкурентам рядом",
                            "Загрузка и свободные окна на ближайшие 5 дней",
                            "Цены по ключевым услугам (до 5 услуг в сравнении)",
                            "Замена конкурентов в любой момент, если кто-то стал неактуален"
                    ),
                    false
            ),
            new TariffPlan(
                    "rhythm",
                    "Ритм",
                    "Успевать реагировать на изменения каждую неделю",
                    1470,
                    5,
                    10,
                    7,
                    7,
                    7,
                    false,
                    false,
                    "1 раз в неделю",
                    "/assets/pixie/pixie_tier2_assistant.png",
                    List.of(
                            "Всё из «Пульса» + обновление данных раз в неделю по 5 конкурентам",
                            "Сравнение цен по 10 услугам",
                            "История цен и загрузки за 7 дней и прогноз на 7 дней вперёд",
                            "Режим «только изменения»: цены, мастера, отзывы — без лишней воды"
                    ),
                    true
            ),
            new TariffPlan(
                    "horizon",
                    "Горизонт",
                    "Знать в тот же день и планировать вперёд",
                    4750,
                    10,
                    25,
                    1,
                    14,
                    14,
                    true,
                    false,
                    "Каждый день + уведомления в тот же день",
                    "/assets/pixie/pixie_tier3_advisor.png",
                    List.of(
                            "Всё из «Ритма» + ежедневное обновление данных по 10 конкурентам",
                            "Сравнение цен по 25 услугам",
                            "История цен и загрузки за 14 дней и прогноз на 14 дней вперёд",
                            "Уведомления об изменениях в тот же день"
                    ),
                    false
            )
    );

    public static final List<IncludedHelper> INCLUDED_HELPERS = List.of(
            new IncludedHelper(
                    "creative_director",
                    "Креативный директор",
                    "Подбирает идеи акций, постов и предложений для клиентов с опорой на пустые окна и спрос у конкурентов рядом.",
                    "Входит в «Ритм» и «Горизонт»",
                    List.of("rhythm", "horizon"),
                    "sparkles"
            ),
            new IncludedHelper(
                    "system_assistant",
                    "Помощник по системе",
                    "Помогает настроить список конкурентов, сравнение услуг и отвечает на вопросы по работе кабинета Пикси.",
                    "Бесплатно на всех тарифах",
                    List.of("pulse", "rhythm", "horizon"),
                    "help"
            )
    );

    public static final List<AddonItem> ADDONS = List.of(
            new AddonItem(
                    "extra_competitor", "MICRO", "+1 конкурент в наблюдение",
                    "Добавляет ещё один салон сверх лимита тарифа без перехода на старший план.",
                    170, "₽ / мес", true, "building-plus", List.of(), false
            ),
            new AddonItem(
                    "extra_recipient", "MICRO", "+1 получатель отчётов",
                    "Отчёты приходят дополнительно вашему управляющему или партнёру в Telegram.",
                    70, "₽ / мес", true, "user-plus", List.of(), false
            ),

            new AddonItem(
                    "helper_hr", "HELPER", "Охотник за головами (HR)",
                    "Показывает приходы и уходы мастеров у салонов рядом. Грейд выбирается при подключении, повысить можно в любой момент.",
                    370, "₽ / мес", true, "hr",
                    List.of(
                            new AddonOption("intern", "Грейд «Стажёр» (до 5 салонов)", 370, "₽ / мес"),
                            new AddonOption("assistant", "Грейд «Ассистент» (до 15 салонов)", 770, "₽ / мес"),
                            new AddonOption("advisor", "Грейд «Советник» (весь район, до 30 салонов)", 1470, "₽ / мес")
                    ),
                    false
            ),
            new AddonItem(
                    "helper_marketer", "HELPER", "Цифровой маркетолог",
                    "Собирает акции, спецпредложения и активность конкурентов во ВКонтакте и Telegram.",
                    370, "₽ / мес", false, "megaphone", List.of(), false
            ),
            new AddonItem(
                    "helper_lawyer", "HELPER", "Бизнес-юрист «Ревизор»",
                    "Следит за требованиями законодательства для салона: персональные данные, реклама, санитарные нормы.",
                    370, "₽ / мес", false, "scales", List.of(), false
            ),

            new AddonItem(
                    "report_secret_shopper", "ONETIME", "Тайный покупатель",
                    "Полный разовый PDF по любому одному салону: весь прайс, мастера, загрузка, рейтинг и свежие отзывы.",
                    390, "₽ разово", true, "eye", List.of(), true
            ),
            new AddonItem(
                    "report_far_horizon", "ONETIME", "Дальние горизонты",
                    "Расписание отслеживаемых конкурентов на 15 или 30 дней вперёд перед праздниками и высоким сезоном.",
                    670, "₽ разово", false, "calendar",
                    List.of(
                            new AddonOption("15d", "Прогноз на 15 дней вперёд", 670, "₽ разово"),
                            new AddonOption("30d", "Прогноз на 30 дней вперёд", 1270, "₽ разово")
                    ),
                    false
            ),
            new AddonItem(
                    "report_time_machine", "ONETIME", "Машина времени (архив за месяц)",
                    "Месяц событий у конкурента: загрузка по дням недели, изменения цен, приходы и уходы мастеров.",
                    870, "₽ разово", false, "clock", List.of(), false
            ),
            new AddonItem(
                    "report_client_audit", "ONETIME", "Аудит: мой бизнес глазами клиента",
                    "Разбор того, как салон выглядит со стороны: понятность прайса, фото мастеров, ответы на отзывы.",
                    870, "₽ разово", true, "search", List.of(), false
            )
    );

    private TariffCatalog() {}

    public static TariffPlan findExact(String code) {
        if (code == null || code.isBlank()) return null;
        String c = code.trim().toLowerCase(Locale.ROOT);
        for (TariffPlan p : PLANS) {
            if (p.code().equals(c)) return p;
        }
        return null;
    }

    public static TariffPlan resolve(String code) {
        if (code == null || code.isBlank()) return PLANS.get(1); // default Ритм
        TariffPlan exact = findExact(code);
        if (exact != null) return exact;
        String c = code.trim().toLowerCase(Locale.ROOT);
        if (c.contains("espresso") || c.contains("intern") || c.contains("start")) return PLANS.get(0);
        if (c.contains("cold") || c.contains("advisor") || c.contains("pro")) return PLANS.get(2);
        return PLANS.get(1);
    }

    public static AddonItem findAddon(String code) {
        if (code == null) return null;
        for (AddonItem a : ADDONS) {
            if (a.code().equalsIgnoreCase(code.trim())) return a;
        }
        return null;
    }

    public static AddonOption findAddonOption(AddonItem addon, String optionKey) {
        if (addon == null || addon.options() == null || addon.options().isEmpty()) return null;
        if (optionKey == null || optionKey.isBlank()) return addon.options().get(0);
        String k = optionKey.trim().toLowerCase(Locale.ROOT);
        for (AddonOption opt : addon.options()) {
            if (opt.key().equalsIgnoreCase(k)) return opt;
        }
        return addon.options().get(0);
    }
}
