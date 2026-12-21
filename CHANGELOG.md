<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <b>Deutsch</b> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <a href="CHANGELOG.en.md">English</a>

# Änderungen

**Alle Neuerungen in Ephyro, die neueste Version zuerst.**

[Download](../../releases/latest) · [README](README.md)

</div>

## 0.2.0

- Neue Startseite: großer Kopfbereich mit Titel, Jahr, Laufzeit, Bewertung, Genres und Inhalt des gewählten Films oder der Serie
- Eigene Farben: Violett-Rosa wie die Qualle statt Jellyfin-Blau, das gewählte Poster bekommt einen Farbrahmen und als einziges seinen Titel
- Flüssigeres Blättern: die Poster der nächsten Reihe und der nächsten Zeilen werden schon vorgeladen
- Neue Einstellung „Transkodieren“ (Automatisch, Nie, Immer) mit kurzem Hinweis, warum der Server gerade umwandelt
- Tunnel-Wiedergabe als Option gegen Ruckeln und Versatz von Ton und Bild
- Leichtmodus für schwache Sticks: keine Überblendungen, keine unscharfen Platzhalter und Hintergründe
- Startseite neu laden: auf der Startseite noch einmal „Startseite“ drücken

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-de-7.svg" alt="7 Fehlerbehebungen – Liste anzeigen"></picture></summary>

<br>

| Bereich | Was jetzt besser ist |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Startseite-8B5CF6?style=flat-square" alt="Startseite"></picture> | Reihen flackern nicht mehr und der Fokus bleibt stehen, wenn sich der Fortschritt eines Eintrags ändert |
| <picture><img src="https://img.shields.io/badge/Startseite-8B5CF6?style=flat-square" alt="Startseite"></picture> | Viele Server-Meldungen auf einmal laden die Startseite nur noch einmal neu statt bei jeder Meldung |
| <picture><img src="https://img.shields.io/badge/Wiedergabe-F59E0B?style=flat-square" alt="Wiedergabe"></picture> | Bilder im Speicher nehmen dem Wiedergabe-Puffer keinen Platz mehr weg: der Bild-Speicher ist begrenzt und wird vor jedem Video geleert |
| <picture><img src="https://img.shields.io/badge/Musik-EC4899?style=flat-square" alt="Musik"></picture> | Musik-Warteschlange und Mediensitzung halten beim Springen und Entfernen die Oberfläche nicht mehr an |
| <picture><img src="https://img.shields.io/badge/Live--TV-10B981?style=flat-square" alt="Live-TV"></picture> | Der Programmführer baut sich schneller auf, Sender werden gebündelt statt einzeln eingefügt |
| <picture><img src="https://img.shields.io/badge/Live--TV-10B981?style=flat-square" alt="Live-TV"></picture> | Zeitfenster ohne Programmdaten haben wieder die richtige Endzeit |
| <picture><img src="https://img.shields.io/badge/Sicherheit-EF4444?style=flat-square" alt="Sicherheit"></picture> | Videoadressen landen nicht mehr samt Zugangsschlüssel im Systemprotokoll |

</details>

## 0.1.0

- Erste eigene Version auf Basis von Jellyfin für Android TV 0.20.2
- Film- und Serien-Übersicht blättert flüssig, Hintergrundbilder brauchen nur noch einen Bruchteil des Speichers
- Läuft neben der offiziellen App, ohne dass sich beide am Server gegenseitig abmelden
- Aktualisiert sich selbst: neue Versionen kommen direkt von GitHub und werden nur mit gültiger Signatur installiert
- Bibliotheken öffnen sich, ohne auf den Server zu warten
- „Großer“ und „Sehr großer“ Puffer halten bei hohen Bitraten wirklich so viele Sekunden vor wie angegeben
- Eigenes Symbol und TV-Banner
