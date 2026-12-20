# GoodMood

Дневник эмоций на двоих: отмечаете настроение и видите общий календарь. Есть Android-приложение и сайт.

Записи шифруются на устройстве, сервер видит только зашифрованные данные. Подробнее в [docs/CRYPTO.md](docs/CRYPTO.md).

## Установка

- **Android:** `GoodMood.apk` в [Releases](../../releases).
- **iPhone / компьютер:** сайт [booperflow.github.io/goodmood](https://booperflow.github.io/goodmood/), на iPhone «Поделиться → На экран „Домой“».

## Сборка

```bash
npm install && npm run dev          # сайт (React)
cd android && ./gradlew assembleDebug   # Android (Kotlin, Compose)
```
