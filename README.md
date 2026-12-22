<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <b>Deutsch</b> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <a href="README.en.md">English</a>

<img src=".github/icon.png" width="96" alt="">

# Ephyro

**Deine Jellyfin-Mediathek auf dem Fernseher: flüssig, schnell und immer aktuell.**

Für Android TV, Google TV und Fire TV ab Android 6 · kostenlos · ohne Werbung, Konto und Tracking

![Version](https://img.shields.io/github/v/release/Hiarni/Ephyro?label=Version&color=5b6cff)
![Android TV](https://img.shields.io/badge/Android_TV-ab_Android_6-3ddc84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7f52ff?logo=kotlin&logoColor=white)
![Lizenz](https://img.shields.io/badge/Lizenz-GPL--2.0-f5a623)

[**APK herunterladen**](../../releases/latest) · [**Alle Versionen**](../../releases) · [**Änderungen**](CHANGELOG.md)

<img src=".github/screenshots/titelbild.webp" width="100%" alt="Ephyro">

| Startseite | Bibliothek |
| :---: | :---: |
| <img src=".github/screenshots/startseite.webp" width="420" alt="Startseite"> | <img src=".github/screenshots/bibliothek.webp" width="420" alt="Bibliothek"> |

| Detailseite | Serie |
| :---: | :---: |
| <img src=".github/screenshots/details.webp" width="420" alt="Detailseite"> | <img src=".github/screenshots/serie.webp" width="420" alt="Serie"> |

| Technische Details | Einstellungen |
| :---: | :---: |
| <img src=".github/screenshots/technik.webp" width="420" alt="Technische Details"> | <img src=".github/screenshots/einstellungen.webp" width="420" alt="Einstellungen"> |

<sub>Alle Titel, Cover und Personen in den Bildern sind erfunden.</sub>

</div>

## Was Ephyro anders macht

| | |
|:--|:--|
| **Flüssige Übersicht** | Filme und Serien lassen sich ohne Ruckeln durchblättern, auch auf schwachen Sticks |
| **Sparsam mit Speicher** | Hintergrundbilder in Bildschirmgröße statt in voller 4K-Auflösung |
| **Läuft neben der offiziellen App** | Eigenes Paket und eigene Geräte-ID, keine gegenseitige Abmeldung am Server |
| **Updates direkt aus der App** | Prüft GitHub alle paar Stunden, zeigt eine neue Version oben in der Leiste und ganz oben in den Einstellungen, installiert nur Versionen mit gültiger Signatur |
| **Puffer, der hält, was er verspricht** | „Großer“ Puffer nutzt den Speicher des Geräts, statt bei 4K nach wenigen Sekunden aufzuhören |
| **Bibliotheken in der Leiste** | Filme, Serien, Musik und alle eigenen Bibliotheken stehen oben neben Startseite und Favoriten, auch bei anderen Namen |
| **Detailseite im Kino-Stil** | Scharfes Hintergrundbild, Logo des Titels, alle Angaben in einer Spalte, technische Details als Karten je Spur; Darsteller in vier Größen, Darsteller und Kapitel ausblendbar |
| **Trailer mit deiner App** | Trailer aus dem Internet öffnen in SmartTube, YouTube oder einer anderen App deiner Wahl |
| **Größe nach Wunsch** | Die ganze Oberfläche von 80 bis 120 %, Cover je Bibliothek stufenlos von 50 bis 200 % (auf Wunsch für alle Bibliotheken auf einmal), rund oder eckig, Abstand zwischen den Covern, Hintergrund für jede Reihe der Startseite und jede Bibliothek einzeln |
| **Eigener Look „Tiefsee“** | Nachtblauer Grund, runde Knöpfe in Lavendel und Violett, großer Kopfbereich auf der Startseite, dezenter Rahmen um den gewählten Titel |
| **Favoriten und Filter** | Eigener Reiter für alle Favoriten; in der Bibliothek Chips für Sortierung, Ungesehen, Favoriten, Genre und A–Z sowie eine Buchstabenleiste |
| **Transkodieren im Griff** | Automatisch, Nie oder Immer, mit Hinweis, warum der Server gerade umwandelt |
| **Tunnel-Wiedergabe** | Als Option gegen Ruckeln und Versatz von Ton und Bild |
| **Leichtmodus** | Für schwache Sticks: keine Überblendungen, keine unscharfen Platzhalter und Hintergründe |
| **Spulen mit der Fernbedienung** | Links/Rechts spult direkt, mit Vorschaubild der Zielstelle; gedrückt halten wird schneller |
| **Schlaf-Timer und Nachtmodus** | Pause nach 15 bis 90 Minuten oder am Ende der Folge; der Nachtmodus gleicht laute und leise Stellen an |
| **Startseite sofort da** | Weiterschauen und neue Titel erscheinen aus dem Zwischenspeicher, noch bevor der Server antwortet |

## Installieren

1. Auf dem Fernseher eine App zum Laden von Dateien installieren, etwa **Downloader** (Fire TV und Google TV).
2. Dort `https://github.com/Hiarni/Ephyro/releases/latest/download/Ephyro.apk` öffnen und installieren.
3. Ephyro starten, Server-Adresse eingeben und anmelden.

Ephyro läuft neben der offiziellen Jellyfin-App, beide können gleichzeitig installiert sein. Ab 0.3.0 läuft Ephyro nur auf Geräten mit ARM-Prozessor, also auf allen Fire-TV-Sticks, Google-TV-Geräten und Android-TV-Boxen der letzten Jahre.

## Updates

Ephyro sucht alle paar Stunden selbst nach einer neuen Version. Gibt es eine, steht oben in der Leiste neben den
Einstellungen ein Hinweis „Update“. Ein Klick darauf oder **Einstellungen › Nach Updates suchen** (ganz oben) lädt und
installiert sie direkt. Installiert wird nur ein
Paket, dessen Signatur zum fest eingebauten Schlüssel passt.

## Grundlage

Ephyro baut auf [Jellyfin für Android TV](https://github.com/jellyfin/jellyfin-androidtv) 0.20.2 auf, geschrieben von den
Jellyfin-Mitwirkenden. Es ist eine eigenständige Weiterentwicklung und kein offizielles Jellyfin-Projekt. Wie das
Original steht Ephyro unter der [GNU GPL 2.0](LICENSE).
