<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <b>Deutsch</b> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <a href="README.en.md">English</a>

<img src=".github/screenshots/banner.webp" width="100%" alt="Ephyro">

# Ephyro

**Deine Jellyfin-Mediathek auf dem Fernseher: flüssig, schnell und immer aktuell.**

Für Android TV, Google TV und Fire TV ab Android 6 · kostenlos · ohne Werbung, Konto und Tracking

![Version](https://img.shields.io/github/v/release/Hiarni/Ephyro?label=Version&color=5b6cff)
![Android TV](https://img.shields.io/badge/Android_TV-ab_Android_6-3ddc84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7f52ff?logo=kotlin&logoColor=white)
![Lizenz](https://img.shields.io/badge/Lizenz-GPL--2.0-f5a623)

[**APK herunterladen**](../../releases/latest) · [**Alle Versionen**](../../releases) · [**Änderungen**](CHANGELOG.md)

</div>

## Highlights

### Flüssig, und zwar gemessen

<img src=".github/screenshots/tempo.webp" width="100%" alt="Jellyfin für Android TV 0.20.2, Ephyro 0.1 und Ephyro 1.4 im Vergleich. Blättern: Filme, ausgefallene Bilder je Sekunde 38,7, 38,5 und 1,3; Filme, langsamstes Bild 357, 364 und 42 ms; Startseite, ausgefallene Bilder je Sekunde 25,3, 24,2 und 0,0. Warten: Film öffnen 402, 472 und 352 ms; Film starten 1,36, 1,46 und 1,18 s; Bibliothek öffnen 1,09, 1,20 und 0,93 s; App-Start bis zum ersten Bild 1,59, 1,58 und 1,85 s, bis zum ersten Cover 2,40, 2,31 und 2,23 s.">

<sub>Gemessen auf einem Fire-TV-Fernseher mit rund 700 Filmen, Werkseinstellungen, alle drei Versionen abwechselnd. Beim Blättern Taste gedrückt gehalten, mittlerer Wert aus sechs Durchgängen, beim Warten aus acht.</sub>

- **Bibliotheken laden im Hintergrund ganz nach**, danach springt die Buchstabenleiste sofort zum Ziel
- **Startseite sofort da:** Weiterschauen, Als Nächstes und neue Titel kommen aus dem Zwischenspeicher, noch bevor der Server antwortet
- **Filme und Serien öffnen ohne Warten:** Der markierte Titel lädt schon vorab, seine Seite ist nach OK meist sofort vollständig da
- **Schneller Filmstart:** Vorspänne fragt Ephyro schon ab, während die Filmseite offen ist
- **Bibliotheken sofort gefüllt:** Die Karten vom letzten Besuch sind gleich da und werden im Hintergrund erneuert
- **Hellwach nach jeder Pause:** Das WLAN bleibt wach, solange Ephyro zu sehen ist, und jeder Druck wird schnell beantwortet
- **Sparsam mit Speicher:** Hintergrundbilder in Bildschirmgröße statt in voller 4K-Auflösung

### Altlasten über Bord

<img src=".github/screenshots/altlasten.webp" width="100%" alt="Ballast abgeworfen: 13.529 Zeilen Java, Leanback, 36 XML-Layouts und der alte Player sind weg.">

Ephyro ist komplett in Kotlin geschrieben, im eigenen Code steht keine Zeile Java mehr. Die alte Fernseh-Bibliothek
Leanback ist raus, jede Seite ist mit Jetpack Compose neu gebaut, und statt zweier Player gibt es einen.

### Alles nach deinem Geschmack

<img src=".github/screenshots/farben.webp" width="100%" alt="Vier Farbschemas: Dunkel, Klassischer Smaragd, Gedämpftes Violett und Schwarz">

- **Vier Farbschemas** für die ganze App, darunter Schwarz für OLED-Fernseher
- **Größe von 50 bis 120 %** für die Oberfläche, dazu eigene Cover-Größen je Bibliothek und je Reihe
- **„Kürzlich hinzugefügt“ nach Maß:** 5 bis 100 Titel, für jede Reihe einzeln, auf Wunsch auch mit schon Gesehenem
- **Fokusrahmen, Abzeichen und Uhr** in vielen Formen und Farben, Abzeichen für jede Medienart einzeln
- **Reihenfolge selbst bestimmen:** Leiste oben, Reihen der Startseite, Knöpfe und Reihen der Detailseite, Knöpfe im Player; auch die Seite, mit der Ephyro startet
- **Übersichtliche Einstellungen:** nach Bereichen sortiert, am Rand siehst du immer, wo du bist und wie viel noch kommt
- **Einstellungen mitnehmen:** beim eigenen Benutzer auf dem Server sichern und auf dem nächsten Gerät einlesen

<img src=".github/screenshots/anpassen.webp" width="100%" alt="Fokusrahmen, Abzeichen, Uhr und Untertitel einstellen, die Vorschau steht immer oben">

Fokusrahmen, Abzeichen, Uhr und Untertitel zeigen beim Einstellen sofort eine Vorschau.

### Sehen, was wirklich passiert

<img src=".github/screenshots/technik.webp" width="100%" alt="Technische Details: Wiedergabe direkt oder umgewandelt, Video, Ton und Untertitel als Karten">

Die technischen Details zeigen schon vor dem Start, ob der Film direkt läuft oder der Server ihn umwandelt, und warum.

## Was noch drinsteckt

| | |
|:--|:--|
| **Ein Player, drei Stile** | Info-Pause, Kino-Leiste oder Leiste mit Seitenfach; die Pause zeigt Beschreibung, Formate und Kapitel oder die nächsten Folgen, auf Wunsch auch nur das Bild; danach geht es, wenn du magst, ein paar Sekunden früher weiter |
| **Spulen mit der Fernbedienung** | Links/Rechts spult direkt, mit Vorschaubild der Zielstelle, wenn der Server welche hat; gedrückt halten wird schneller |
| **Untertitel im Griff** | Online suchen, wenn der Server einen Anbieter hat, zeitlich verschieben in Schritten von 0,1 Sekunden, und bei offener Steuerung rutschen sie nach oben |
| **Bild und Ton im Lot** | Ton zeitlich verschieben, und die Wiedergabeinformationen sagen live, ob Gerät, Netz oder Server bremst |
| **Weckt deinen Server** | Schläft der Rechner mit deiner Mediathek, weckt Ephyro ihn beim Start auf Wunsch per Wake-on-LAN; nur im Heimnetz, einschalten unter **Einstellungen › Konten und Server** |
| **Ton und Untertitel vorab** | Schon auf der Filmseite wählen, und einen einzelnen Film auf Wunsch mit einem anderen Player abspielen |
| **Weiterschauen, auch nach Stromausfall** | Die Stelle wird laufend am Server gespeichert; was du nicht zu Ende sehen willst, nimmst du über das Menü aus der Reihe |
| **Als gesehen markieren, oder nicht** | Für Filme und Folgen getrennt abschaltbar |
| **Menü auf jeder Karte** | OK gedrückt halten: abspielen, mischen, einreihen, als gesehen markieren, merken oder zur Wiedergabeliste hinzufügen |
| **Intro, Rückblick und Abspann** | Für jede Art einzeln: fragen, von selbst überspringen oder laufen lassen; danach kommt die nächste Folge, die Wartezeit stellst du ein |
| **Schläfst du schon?** | Auf Wunsch fragt Ephyro nach mehreren Folgen oder Stunden nach, ob noch jemand zuschaut |
| **Untertitel nach Maß** | Größe, Farben, Umrandung und Abstand vom Rand, mit Vorschau |
| **Schlaf-Timer und Nachtmodus** | Pause nach 15 bis 90 Minuten oder am Ende der Folge; der Nachtmodus gleicht laute und leise Stellen an |
| **Spoiler-Schutz** | Auf Wunsch bleiben Bild und Beschreibung ungesehener Folgen verborgen |
| **Serien ohne Umwege** | Staffeln als Reiter, die Folgen gleich darunter, ein Knopf macht bei der nächsten ungesehenen weiter; Intro und Rückblick auf Wunsch erst ab der zweiten Folge am Stück überspringen |
| **Merkliste und „Überrasch mich“** | Filme und Serien für später merken, auf jedem Gerät gleich; „Überrasch mich“ schlägt einen ungesehenen Film vor, und nach einem Film erscheint der nächste Teil der Reihe |
| **PIN je Benutzer** | Auf Wunsch beim Öffnen der App und beim Wechseln, nur auf diesem Gerät; schützt Konten, die ein Passwort haben |
| **Mischen und Wiedergabelisten** | Alles oder nur Ungesehenes mischen; Wiedergabelisten am Fernseher anlegen, füllen und sortieren, sie machen beim ersten nicht gesehenen Titel weiter |
| **Programmführer** | Lädt Sendungen in Portionen und bleibt auch mit über hundert Sendern flüssig; Zeitzone selbst wählbar |
| **Favoriten und Filter** | Herz und Lesezeichen oben führen direkt zu Favoriten und Merkliste; Favoriten auf Wunsch auch als Reihe auf der Startseite; in der Bibliothek Chips für Sortierung (umkehrbar), Ungesehen, Favoriten, Genre und A–Z, dazu Jahrzehnt, 4K und Studio |
| **Suche mit Gedächtnis** | Tippen oder sprechen; die letzten acht Suchen stehen bereit, solange das Suchfeld leer ist; der Verlauf lässt sich löschen |
| **Musik mit Liedtext** | Der Text läuft mit, wenn der Server einen hat, dazu Warteschlange und Instant-Mix; beim Stöbern spielt die Musik weiter |
| **Live-TV aufnehmen** | Einzelne Sendungen oder ganze Serien direkt aus dem Programmführer, wenn dein Server und dein Konto es erlauben |
| **Fotos** | Alben ansehen oder als Diashow abspielen |
| **Anmelden fast ohne Tippen** | Ephyro findet Server im Heimnetz und meldet dich mit Quick Connect an; mehrere Server und Konten nebeneinander |
| **Auf dem Startbildschirm** | Eigene Kanäle und „Weiterschauen“ auf Android TV ab Version 8, Treffer aus deiner Mediathek in der Suche des Geräts |
| **Bild passend zum Fernseher** | Bildwiederholrate an den Film anpassen, HDR-Formate einzeln übersteuern, Zoom und Tempo beim Ansehen ändern |
| **Transkodieren im Griff** | Automatisch, Nie oder Immer |
| **Großer Puffer** | Nutzt den Speicher des Geräts, statt bei 4K nach wenigen Sekunden aufzuhören |
| **Trailer mit deiner App** | Trailer aus dem Internet öffnen in SmartTube, YouTube oder einer anderen App deiner Wahl |
| **Bildschirmschoner mit Einbrennschutz** | Bilder, Titel und Uhr bewegen sich langsam |
| **Für schwache Sticks** | Der Leichtmodus lässt Überblendungen und Unschärfe weg, Tunnel-Wiedergabe gibt es als Option |
| **Läuft neben der offiziellen App** | Eigenes Paket und eigene Geräte-ID, keine gegenseitige Abmeldung am Server |
| **Updates direkt aus der App** | Prüft GitHub alle paar Stunden und installiert nur Versionen mit gültiger Signatur |

## Ein Blick in die App

<div align="center">

| Startseite | Bibliothek |
| :---: | :---: |
| <img src=".github/screenshots/startseite.webp" width="420" alt="Startseite"> | <img src=".github/screenshots/bibliothek.webp" width="420" alt="Bibliothek"> |

| Detailseite | Serie |
| :---: | :---: |
| <img src=".github/screenshots/details.webp" width="420" alt="Detailseite"> | <img src=".github/screenshots/serie.webp" width="420" alt="Serie"> |

| Filter | Wiedergabeliste |
| :---: | :---: |
| <img src=".github/screenshots/filter.webp" width="420" alt="Filter nach Jahrzehnt, 4K und Studio"> | <img src=".github/screenshots/liste.webp" width="420" alt="Wiedergabeliste mit dem Menü eines Titels"> |

| Pause im Player | Programmführer |
| :---: | :---: |
| <img src=".github/screenshots/player.webp" width="420" alt="Pause im Player"> | <img src=".github/screenshots/livetv.webp" width="420" alt="Programmführer"> |

| Favoriten | Suche |
| :---: | :---: |
| <img src=".github/screenshots/favoriten.webp" width="420" alt="Favoriten nach Filmen und Serien"> | <img src=".github/screenshots/suche.webp" width="420" alt="Suche mit Treffern in Filmen, Alben und Sammlungen"> |

| Nächste Folge | Nächster Film der Reihe |
| :---: | :---: |
| <img src=".github/screenshots/folge.webp" width="420" alt="Als Nächstes: die nächste Folge startet gleich"> | <img src=".github/screenshots/teil.webp" width="420" alt="Der nächste Teil der Filmreihe mit Abspielen, Merken und Fertig"> |

| Bist du noch am schauen? | Anmelden mit Quick Connect |
| :---: | :---: |
| <img src=".github/screenshots/schlaf.webp" width="420" alt="Frage nach mehreren Folgen am Stück: Verlassen oder Weiterschauen"> | <img src=".github/screenshots/anmelden.webp" width="420" alt="Anmelden mit einem Code statt mit Passwort"> |

| Musik | Bildschirmschoner |
| :---: | :---: |
| <img src=".github/screenshots/musik.webp" width="420" alt="Musik"> | <img src=".github/screenshots/schoner.webp" width="420" alt="Bildschirmschoner"> |

<sub>Alle Titel, Cover und Personen in den Bildern sind erfunden.</sub>

</div>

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

Auf Android 7 bis 11 (Fire OS 6 bis 8) lässt sich Ephyro nach jedem Update einmal im Hintergrund vollständig
vorübersetzen und läuft danach gleich mit vollem Tempo. Das dauert etwa eine Minute.

Ab Android 12 öffnet sich die App etwas schneller, weil jeder Version ein aufgenommenes Startprofil beiliegt.

## Grundlage

Ephyro baut auf [Jellyfin für Android TV](https://github.com/jellyfin/jellyfin-androidtv) 0.20.2 auf, geschrieben von den
Jellyfin-Mitwirkenden. Es ist eine eigenständige Weiterentwicklung und kein offizielles Jellyfin-Projekt. Wie das
Original steht Ephyro unter der [GNU GPL 2.0](LICENSE).
