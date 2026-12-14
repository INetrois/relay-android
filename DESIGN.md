# Relay UI

Relay is an Android catalog for people who want an app, not a release dashboard. Keep the interaction order: **find an app → open its page → download → confirm in Android**.

## Visual direction

Use [TikTok You's settings](https://ttyou.app/kb/settings/) as a reference for grouping and restraint, not for branding. Keep Relay's own identity and [Material 3 Compose](https://developer.android.com/develop/ui/compose/designsystems/material3) components.

- Group related settings on quiet tonal surfaces. Use short titles, consistent row heights, native switches and a second line only when it answers a question.
- Keep one clear primary action. In search and the library, let the real app icon, name and state carry the hierarchy. Use a neutral app glyph when there is no trustworthy icon; never substitute a letter or pretend a repo avatar belongs to the app.
- Use compact source labels where provenance matters. Avoid decorative hero cards, fake metrics, stacked badges and descriptions that repeat the label.
- Use wallpaper-derived color on Android 12+ where enabled, and semantic foreground/surface pairs in both themes. Do not rely on color alone for state. Interactive targets are at least 48 dp.
- Use motion to show where a state changed: navigation, expanding the file picker, and inserting or updating list rows. No looping decoration. Honor Android's animator scale.

## Words and actions

- **Завантажити** is the default; APK filenames do not appear until **Вибрати APK** is opened.
- **Оновити** applies to an installed app with a newer candidate. Android always has the last word on package identity, signature and installation.
- Adding and importing repositories starts version tracking, not installing. The optional background-check switch remains the user's choice.
- Say **Немає сумісного APK**, not «Помилка», when the repository simply does not publish a compatible standalone APK. A connection error should offer a retry or explain what to do next.
- For a first install, favor the upstream APK. For later installs, prefer the chosen flavor when known. Never treat different signers as interchangeable.

Review reference: [Anti Slop](https://github.com/miqdadbadjuber/anti-slop). Apply the checks to interface and copy; do not add decorative controls, fake progress, or new permissions just to make the screen look full.

## Автор і нові палітри

Поле **Автор** згорнуте за замовчуванням і необов’язкове. Його значення локальне; власник джерела не видається за автора програми. Встановлення, пошук і відстеження не залежать від заповнення цього поля.

Нові палітри змінюють семантичні кольори теми, а не вигляд окремих програм. Групи, значки та короткі переходи мають підказувати, де змінюється стан. Поява іконки оновлює лише її картку.
