# Cola Akcie SK – Natívna Android aplikácia (Kotlin + ML Kit OCR)

Samostatná Android aplikácia (bez externého servera), ktorá priamo v mobile sťahuje aktuálne akcie na **Coca-Cola** a **Pepsi** (`1,5 l` a `2 l`) v obchodoch **Billa, Kaufland, Tesco, Lidl, Biedronka** z `kompaszliav.sk` a pri chýbajúcom objeme v texte používa offline **Google ML Kit OCR** priamo na zariadení.

## Automatický build APK cez GitHub Actions (bez Android Studia)
1. Vytvorte nový repozitár na GitHub (môže byť súkromný / Private).
2. Nahrajte do neho **obsah** rozbaleného priečinka `cola-akcie-android` (v koreni repozitára musia byť súbory `build.gradle.kts`, `settings.gradle.kts`, priečinok `app/` a `.github/workflows/build-apk.yml`).
3. Otvorte kartu **Actions** v repozitári na GitHub → kliknite na workflow **Build Android APK** (spustí sa automaticky po nahraní, prípadne ho spustíte cez **Run workflow**).
4. Po dokončení (cca 3 – 5 minút) stiahnite v spodnej časti behu artefakt **ColaAkcieSK-APK**, rozbaľte ZIP a nainštalujte `ColaAkcieSK.apk` do Android telefónu (Android 8.0+ / API 26+).

## Technické poznámky
- GitHub Actions stiahne Gradle `8.10.2` a JDK `17` automaticky (`gradle/actions/setup-gradle@v4`), spustí unit testy (`gradle testDebugUnitTest`) a zostaví debug-podpísané APK (`gradle assembleDebug`), ktoré je hneď inštalovateľné bez nastavovania vlastného signing keystore.
- Pri inštalácii mimo Google Play Android vyzve na povolenie inštalácie z neznámeho zdroja a Google Play Protect môže zobraziť upozornenie na neovereného vývojára.
- ML Kit Latin OCR model je zabalený priamo v APK (funguje offline bez sťahovania cez Play Services).
