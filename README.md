# HASPlugin

Ein Hide-and-Seek Plugin fuer **Paper**, **Purpur** (26.4.1) und **Folia** (26.3). Eine JAR fuer alle drei.

> Es werden keine weiteren Plugins gebraucht.

---

## Features

- Vollstaendiges Hide-and-Seek Spielsystem
- Konfigurierbarer Countdown-Timer mit Versteck-Phase
- Automatisches Rundenende nach konfigurierbarer Maximalzeit (optional)
- XP-Bar und Action-Bar zeigen die verbleibende Rundenzeit an
- `/has maxtime set|add|remove <min>` zum Live-Anpassen der Maximalzeit
- Vote-System zum Skippen des Timers
- Optionale MySQL-Statistiken (Kills, Wins, Spielzeit, ...)
- Hider-Wins werden bei Rundenende korrekt fuer alle Verstecker gezaehlt
- Physische Leaderboards mit Auto-Scroll (ArmorStand + Interaction Entity)
- Leaderboard "Wins" zeigt Gesamtsiege (Seeker-Wins + Hider-Wins)
- Mehrsprachig (Deutsch & Englisch), Standardsprache Englisch
- Laeuft auf Paper, Purpur und Folia (RegionScheduler, EntityScheduler)
- Felder koennen nicht von Spielern oder Mobs zertrampelt werden (abschaltbar)
- Automatische Config-Migration: fehlende Keys werden ergaenzt, eigene Werte bleiben erhalten

---

## Installation

1. `HasPlugin.jar` in den `plugins/`-Ordner legen
2. Server starten - die Konfiguration wird automatisch erstellt
3. `plugins/HasPlugin/config.yml` anpassen (Spawn, Welt, optional MySQL)
4. Server neu starten oder `/has reload`

---

## Konfiguration (`config.yml`)

```yaml
language: en          # Sprache: de oder en

game:
  default-time: 90    # Versteck-Zeit in Sekunden
  world: world        # Welt, in der gespielt wird
  spawn:
    x: 0.5
    y: 64.0
    z: 0.5
  seeker-glowing: false   # Sucher leuchtet waehrend Versteckphase
  one-hit-kill: false     # Schwert toetet mit einem Treffer
  protect-farmland: true  # Spieler und Mobs koennen keine Felder zertrampeln
  auto-end:
    enabled: false        # Runde endet automatisch nach max-duration-minutes
    max-duration-minutes: 10

statistics:
  enabled: false      # true = MySQL-Statistiken aktivieren
  mysql:
    host: localhost
    port: 3306
    database: hasplugin_db
    username: your_user
    password: your_password
    ssl-mode: PREFERRED  # DISABLED, PREFERRED, REQUIRED, VERIFY_CA oder VERIFY_IDENTITY
```

### Updates der config.yml

- Neue Eintraege werden mit Kommentar ergaenzt, deine Werte bleiben stehen.
- Vor jedem Update auf eine neue Version entsteht eine Kopie, z.B. `config.yml.v6.bak`.
- Befehle wie `/has language` oder `/has maxtime` lesen die Datei vorher neu ein. Aenderungen von Hand gehen also nicht verloren.
- Enthaelt die Datei einen Fehler (z.B. einen Tab), wird sie nicht angefasst. Der Fehler steht in der Konsole.

---

## Befehle

| Befehl | Berechtigung | Beschreibung |
|---|---|---|
| `/has [Zeit]` | `has.start` | Startet ein Spiel (optional mit eigener Sekunden-Angabe) |
| `/has stop` | `has.stop` | Bricht das laufende Spiel ab |
| `/has select <Spieler\|random>` | `has.select` | Waehlt einen Seeker manuell aus (gilt fuer naechste Runde) |
| `/has add <Sek>` | `has.add` | Fuegt Zeit zum Countdown hinzu |
| `/has skip` | `has.skip` | Setzt den Timer sofort auf 5 Sekunden |
| `/has vote` | `has.vote` | Votet fuer einen Timer-Skip (alle Hider muessen voten) |
| `/has unvote` | `has.vote` | Zieht den eigenen Vote zurueck |
| `/has maxtime set\|add\|remove <min>` | `has.maxtime` | Setzt/aendert die maximale Jagd-Dauer (live + Config) |
| `/has beep` | `has.beep` | Spielt einen Beep-Sound in 200-Block-Radius ab |
| `/has board place` | `has.board` | Platziert ein Leaderboard an deiner Position |
| `/has board remove` | `has.board` | Entfernt das naechste Leaderboard (max. 10 Bloecke) |
| `/has reload` | `has.reload` | Laedt Konfiguration und Sprache neu |
| `/has language <de\|en>` | `has.language` | Aendert die Sprache (wird gespeichert) |
| `/has teleportall` | `has.teleportall` | Teleportiert alle Spieler zum Spawn |
| `/has version` | `has.version` | Zeigt die Plugin-Version an |
| `/has help` | `has.help` | Zeigt eine Anleitung zu allen Befehlen, die du benutzen darfst |

---

## Berechtigungen

| Permission | Standard | Beschreibung |
|---|---|---|
| `has.start` | OP | Spiel starten |
| `has.stop` | OP | Spiel stoppen |
| `has.select` | OP | Seeker auswaehlen |
| `has.add` | OP | Zeit hinzufuegen |
| `has.skip` | OP | Timer auf 5s setzen |
| `has.vote` | Alle | Fuer Skip voten / unvoten |
| `has.beep` | Alle | Beep ausloesen |
| `has.board` | OP | Leaderboards verwalten |
| `has.reload` | OP | Plugin neu laden |
| `has.teleportall` | OP | Alle teleportieren |
| `has.language` | OP | Sprache aendern |
| `has.maxtime` | OP | Maximale Rundenzeit aendern |
| `has.version` | Alle | Version anzeigen |
| `has.help` | Alle | Hilfe anzeigen |

---

## Leaderboard

Leaderboards werden als physische ArmorStand-Displays in der Welt platziert:

- Mit `/has board place` wird ein Board an deiner aktuellen Position gespawnt
- Die Boards zeigen die **Top 10** in den Kategorien: Wins, Kills, Deaths, Games, Playtime
- **Wins** = Gesamtsiege (Seeker-Wins + Hider-Wins zusammen)
- Alle **10 Sekunden** wechselt das Board automatisch die Seite
- Rechtsklick auf die **linke** oder **rechte Haelfte der Kopfzeile** blaettert zurueck oder vor, egal von welcher Seite du schaust. Danach pausiert der automatische Wechsel kurz
- Boards ueberleben Server-Neustarts und laden sich automatisch neu

> Leaderboards benoetigen **aktivierte MySQL-Statistiken** in der `config.yml`.

---

## Spielablauf

1. Admin startet das Spiel mit `/has` oder `/has 120` (fuer 120 Sekunden Versteckzeit)
2. Ein zufaelliger Spieler wird als **Seeker** ausgewaehlt. Bei mehr als zwei Spielern nie derselbe zweimal hintereinander. `/has select` legt den Seeker nur fuer die naechste Runde fest
3. Der Seeker erhaelt **Blindheit** und darf sich nicht bewegen - die Hider verstecken sich
4. Nach Ablauf der Zeit darf der Seeker **jagen** - er erhaelt ein Schwert und einen Bogen
5. Das Spiel endet, wenn **alle Hider gefunden** wurden (Seeker gewinnt) oder der **Seeker stirbt** (Hider gewinnen)
6. Falls `auto-end` aktiv ist, endet die Runde automatisch nach der konfigurierten Zeit - die Hider gewinnen
7. XP-Bar zeigt verbleibende Rundenzeit (nur wenn `auto-end` aktiv)
8. Alle Statistiken werden in MySQL gespeichert (falls aktiviert)

---

## Statistiken

Die folgenden Werte werden pro Spieler in MySQL gespeichert:

| Spalte | Beschreibung |
|---|---|
| `games_played` | Gespielte Runden |
| `seeker_wins` | Gewonnene Runden als Seeker |
| `hider_wins` | Gewonnene Runden als Hider |
| `kills` | Kills insgesamt |
| `deaths` | Tode insgesamt |
| `total_playtime_seconds` | Gesamte Spielzeit in Sekunden |

Beim Rundenende werden **alle Teilnehmer** mit `games_played +1` und Spielzeit verbucht.
Gewinnt der Seeker: nur er bekommt `seeker_wins +1`.
Gewinnen die Hider: alle Hider bekommen `hider_wins +1`.

---

## Sprache aendern

```
/has language de
/has language en
```

Die gewaehlte Sprache wird dauerhaft in der `config.yml` gespeichert.

Die Texte liegen in `plugins/HasPlugin/lang/`. Eigene Dateien (z.B. `fr.yml`) sind moeglich. Erlaubt sind Buchstaben, Zahlen, `-` und `_`.
Ist eine Sprachdatei fehlerhaft, bleibt die bisherige Sprache aktiv und du bekommst eine Meldung.
Jede Nachricht ist ein ganzer Satz mit Variablen in Prozentzeichen, z.B. `%time%` oder `%seeker%`.
`%prefix%` geht in jeder Nachricht, den Prefix aenderst du also nur an einer Stelle (`prefix: "[HAS]"`).

---

## Kompatibilitaet

| Software | Version |
|---|---|
| Paper / Purpur | 26.4.1 |
| Folia | 26.3 (neuer gibt es noch nicht) |
| Java | 25 |

---

## Selbst bauen

In IntelliJ den Ordner oeffnen, JDK 25 einstellen und im Maven-Fenster `package` starten. Die JAR liegt danach in `target/`.
Mit `mvn clean package -Dfolia` wird gegen die Folia-API gebaut.

---

*Made by VoidableMoon884*
