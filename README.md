# Driver Helper

> WARNING: THIS CODE HAS ONLY BEEN SEEN BY AI. NO HUMAN HAS REVIEWED IT YET.

`Driver Helper` состоит из двух частей:

- `android-app/` — Android-приложение на Kotlin, которое ищет `M5Stack Dial` по BLE, подключается к нему и в `foreground service` передаёт GPS-скорость.
- `dial-firmware/` — прошивка для `M5Stack Dial 1.1 / ESP32-S3`, которая показывает скорость, график истории и предупреждает о выходе за пороги `MIN/MAX`.

## Медиа

![Dial in car](docs/media/dial-in-car-gauge.jpeg)
![Dial in car history](docs/media/dial-in-car-graph.jpeg)
![Android app screenshot](docs/media/android-app-screenshot.jpeg)

## Структура проекта

- `android-app/` — исходники Android-приложения и Gradle wrapper
- `dial-firmware/` — PlatformIO-проект прошивки
- `docs/` — служебные документы и будущие медиа

## Как это работает

### Android

Приложение:

1. сканирует BLE-устройства
2. показывает найденный `DriverHelper Dial`
3. сохраняет выбранный Dial
4. пока включён `foreground service`, читает GPS
5. сглаживает скорость
6. часто отправляет телеметрию на Dial по BLE

### Dial

Dial:

1. рекламирует свой BLE GATT service
2. принимает пакеты телеметрии от телефона
3. показывает либо круглый спидометр, либо график истории скорости
4. позволяет выставлять пороги `MIN/MAX`
5. подаёт звуковой сигнал при переходе ниже `MIN` или выше `MAX`

## Где хранятся данные

### На телефоне

- выбранный Dial хранится в `SharedPreferences`
- файл настроек: `dial_prefs`
- ключи: `preferred_address`, `preferred_name`
- постоянная история скорости на Android сейчас не хранится

### На Dial

- уставки `MIN/MAX` хранятся в `Preferences`
- namespace: `speedalert`
- ключи: `min`, `max`
- значения переживают перезагрузку устройства

### История скорости для графика

- история графика ведётся на самом Dial
- реализация: `dial-firmware/src/speed_history.cpp`
- формат: кольцевой буфер на `3600` значений
- шаг хранения: примерно `1` усреднённое значение в секунду
- хранение только в RAM
- после перезагрузки или отключения питания история сбрасывается

## Управление

### На телефоне

1. собрать и установить APK
2. открыть приложение
3. выдать `Bluetooth`, `Location` и `Background Location`
4. выбрать найденный Dial в списке
5. нажать `Запустить сервис`

### На Dial

- тап по экрану из меню открывает `Speed Alert`
- тап по `MIN` или `MAX` переводит порог в режим редактирования
- вращение энкодера меняет выбранный порог
- нажатие физической кнопки сохраняет значение
- без режима редактирования кнопка и поворот энкодера переключают `Gauge / Graph`

## Сборка Android

```bash
cd android-app
./gradlew testDebugUnitTest assembleDebug
```

Готовый APK после сборки:

- `android-app/app/build/outputs/apk/debug/app-debug.apk`

Установка на устройство:

```bash
adb install -r android-app/app/build/outputs/apk/debug/app-debug.apk
```

## Сборка и прошивка Dial

Сборка прошивки:

```bash
cd dial-firmware
pio test -e native
pio run -e m5dial
```

Прошивка на Dial:

```bash
cd dial-firmware
pio run -e m5dial -t upload --upload-port /dev/tty.usbmodemXXXX
```

Достаточно подключить устройство кабелем и выполнить команду `upload`.

Если нужен единый локальный `factory bin`, его можно собрать так:

```bash
cd dial-firmware
./scripts/build_factory_bin.sh
```

Результат локальной сборки:

- `dial-firmware/dist/driver-helper-dial-factory.bin`

## Требования

- `Java`
- `Android SDK`
- `adb`
- `PlatformIO`

## Полезно знать

- target для прошивки выбран `m5stack-stamps3`, потому что `M5Stack Dial` использует совместимую платформу на `ESP32-S3`
