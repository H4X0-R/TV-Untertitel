# TV-Untertitel

Ziel: automatische Live-Untertitel als Einblendung über jedem Fernsehbild auf Android TV.

## Schritt 1: TV-Ton-Test

Prüft, ob Android den Ton des normalen Fernsehens intern mitschneiden lässt (ab Android 10).

    ./build.sh
    adb connect IP-VOM-FERNSEHER:5555
    adb install TV-Ton-Test.apk
    adb shell appops set de.tvtontest SYSTEM_ALERT_WINDOW allow

`build.sh` läuft unter Ubuntu 24.04, die nötigen Pakete stehen oben im Skript.
Der Signaturschlüssel wird beim ersten Bauen lokal erzeugt und nicht eingecheckt.

Noch auf keinem echten Gerät getestet.
