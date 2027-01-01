# 🧩 PluginAddonCore – SmartSpawner & PhoenixShop Addon-Module

Willkommen in der offiziellen Dokumentation für **PluginAddonCore** (Version 1.5.1).  
PluginAddonCore erweitert **SmartSpawner** und **PhoenixShop** auf Paper 26.2 (Java 25) um konfigurierbare Spawner-Stapellimits, Sell-Multiplikatoren mit Live-GUI-Preisen, vollständiges natives CoreProtect-Logging sowie mehrseitige ChestShop-Lager.

---

## 📑 Inhaltsverzeichnis
1. [Übersicht & Module](#-übersicht--module)
2. [Befehle & Berechtigungen](#1-befehle--berechtigungen)
3. [Abhängigkeiten & Konfiguration](#2-abhängigkeiten--konfiguration)
4. [Kompilierung & Entwicklung](#3-kompilierung--entwicklung)
5. [Changelog v1.1.1](#4-changelog-v111)
6. [Changelog v1.2.0](#changelog-v120)
7. [Changelog v1.2.1](#changelog-v121)
8. [Changelog v1.2.2](#changelog-v122)
9. [Changelog v1.2.3](#changelog-v123)
10. [Changelog v1.3.0](#changelog-v130)
11. [Changelog v1.4.0](#changelog-v140)
12. [Changelog v1.4.1](#changelog-v141)
13. [Changelog v1.5.0](#changelog-v150)
14. [Changelog v1.5.1](#changelog-v151)

---

## 🧩 Übersicht & Module

* **SmartSpawner-Modul (`spawner/*`):**
  * **Individuelle Stack-Limits:** Per-Player & Permission-basierte Stapellimits für Spawner (`StackLimitService`, `SpawnerStackLimitListener`).
  * **Sell-Multiplikatoren:** Konfigurierbare Basis- und Permission-Multiplikatoren beim Spawner-Verkauf (`SellMultiplierService`, `SpawnerSellMultiplierListener`) inklusive Live-Anzeige der multiplizierten Preise in der SmartSpawner-GUI per ProtocolLib (`SellPriceGuiPacketHook`, `SmartSpawnerPriceBridge`).
  * **CoreProtect-Voll-Logging (`spawner/coreprotect/*`):** Loggt sämtliche SmartSpawner-Aktionen nativ in CoreProtect (`co_block` & `co_container`): Abbauen (einzeln & Sneak-Stack), GUI-Entfernen, Platzieren/Stacken (exakte Stückzahl), Explosionen, Interaktionen sowie alle Item-Entnahmen (Einzel-/Halb-/Stack-Klicks, Take-All, Drop-Page, Sell-All & verlorene Items bei Komplett-Abbau) inklusive `/co inspect` Rechtsklick-Container-Ansicht & Inspector-Schutz.
* **PhoenixShop ChestShop-Modul (`chestshop/*`):**
  * **Mehrseitiges ChestShop-Lager:** Erweitert PhoenixShop-ChestShops um zusätzliche virtuelle Lagerseiten (`ChestShopPageService`, `ChestShopPageGuiManager`, `ChestShopStorageManager`, `ChestShopBufferSynchronizer`) mit nahtloser Synchronisation zur physischen Kiste.

---

## 1. Befehle & Berechtigungen

### 🔹 Befehle (`/pluginaddoncore`, Aliase: `/pac`, `/addoncore`)
| Befehl | Beschreibung | Berechtigung |
| :--- | :--- | :--- |
| `/pac reload` | Lädt alle berechtigten Module neu | `spawner.admin` / `chestshop.admin` |
| `/pac spawner reload` | Lädt das SmartSpawner-Modul neu | `pluginaddoncore.spawner.admin` |
| `/pac spawner multi [Spieler]` | Zeigt den aktiven Sell-Multiplikator (Basis, Permission, Global-Boost, Effektiv) | `pluginaddoncore.spawner.admin` |
| `/pac spawner boost <Multi> <Dauer>` | Startet einen globalen SmartSpawner-Sell-Booster (live in GUIs) | `pluginaddoncore.spawner.admin` |
| `/pac spawner boost <status\|stop>` | Zeigt Status oder stoppt den laufenden globalen Sell-Booster | `pluginaddoncore.spawner.admin` |
| `/pac spawner coreprotect` | Zeigt Status & aktive Logging-Kategorien der CoreProtect-Integration | `pluginaddoncore.spawner.admin` |
| `/pac chestshop reload` | Lädt das ChestShop-Modul & Prefix neu | `pluginaddoncore.chestshop.admin` |
| `/pac chestshop pages [Spieler]` | Zeigt die erlaubten ChestShop-Lagerseiten eines Spielers | `pluginaddoncore.chestshop.admin` |
| `/pac chestshop info` | Zeigt Lager-Details des anvisierten ChestShops | `pluginaddoncore.chestshop.admin` |

### 🔹 Berechtigungen
| Permission | Standard | Beschreibung |
| :--- | :---: | :--- |
| `pluginaddoncore.spawner.admin` | `op` | Verwaltung & Reload des Spawner-Moduls |
| `pluginaddoncore.spawner.stacklimit.bypass` | `op` | Umgeht das individuelle Spawner-Stapellimit (Alias: `stacklimit.bypass`) |
| `pluginaddoncore.chestshop.admin` | `op` | Verwaltung & Reload des PhoenixShop-ChestShop-Moduls |
| `pluginaddoncore.chestshop.pages.bypass` | `op` | Gewährt das konfigurierte Maximal-Limit an ChestShop-Lagerseiten |

---

## 2. Abhängigkeiten & Konfiguration

* **Optional (`softdepend`):** `SmartSpawner`, `ProtocolLib`, `PhoenixShop`, `CoreProtect`
* **Konfiguration:** `plugins/PluginAddonCore/`

---

## 3. Kompilierung & Entwicklung

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-25.0.3"
.\gradlew.bat build --no-daemon
```
Die fertige JAR liegt unter `build/libs/PluginAddonCore-1.5.1.jar`.

---

## 4. Changelog v1.1.1

### 🧹 Command- & Code-Cleanup
* **Versionierung:** Plugin auf Version `1.1.1` angehoben.
* **Subcommands bereinigt (`PluginAddonCoreCommand.java`):** Redundante Subcommand-Aliase (`multiplier`, Top-Level-Shortcuts `multi`/`shop`/`pages`) entfernt, sodass alle Befehle sauber unter `/pac spawner ...` und `/pac chestshop ...` liegen.
* **Deduplizierung:** Doppelte Online-Spieler-Auflösung in `handleMultiCheck` und `handleChestShopPagesCheck` in einen gemeinsamen Helfer `resolveTargetPlayer(...)` zusammengefasst.

---

## Changelog v1.2.0

### 🔄 Automatisches Config-Update & GitHub-Update-Checker
* **Versionierung:** Plugin auf Version `1.2.0` (`+0.1.0` Minor) angehoben.
* **Automatisches Config-Update (`ConfigUtil.loadAndSync`):** Fehlende Optionen in `config.yml` werden bei Start & Modul-Reload automatisch ergänzt, ohne bestehende Werte zu überschreiben.
* **GitHub-Update-Checker:** Prüft beim Start asynchron auf neue Releases (`Z7534/PluginAddonCore`) und informiert Admins (`pluginaddoncore.admin`) beim Join.

---

## Changelog v1.2.1

### 🧹 Session-Leak- & HttpClient-Fix
* **Versionierung:** Plugin auf Version `1.2.1` (`+0.0.1` Patch) angehoben.
* **ChestShop-GUI-Fix (`ChestShopPageGuiManager`):** Bereinigt `activeBySignKey` & `activeByViewer` sofort, falls `InventoryOpenEvent` durch ein anderes Plugin abgebrochen wird (kein gesperrter Shop / Session-Leak mehr).
* **`HttpClient`-Cleanup:** `GitHubUpdateChecker` schließt `HttpClient` per `try-with-resources`.

---

## Changelog v1.2.2

* **Versionierung:** Patch-Update auf `1.2.2`.
* **Build-Fix:** Die Version in der `plugin.yml` wurde nicht neu erzeugt, daher zeigte `/pl` eine alte Version. `processResources` registriert Version und Beschreibung nun als Task-Inputs.

---

## Changelog v1.2.3

### ChestShop-Schild Live-Bestandsupdate (v1.2.3)
- Neuer ChestShopSignUpdater: Aktualisiert die angezeigte verfügbare Item-Anzahl (physische Kiste + alle Zusatzseiten) auf dem PhoenixShop-Schild sofort beim Einlegen/Entnehmen im Multi-Page-GUI sowie nach Trades/Rebalance.

---

## Changelog v1.3.0

### 🔔 Live GitHub-Release-Update-Benachrichtigung im Chat
* **Versionierung:** Plugin auf Version `1.3.0` (`+0.1.0` Minor) angehoben.
* **Live-Update-Checker (`GitHubUpdateChecker`):**
  * Prüft im laufenden Betrieb alle 5 Minuten asynchron mit HTTP-`ETag`/`If-None-Match` (`304 Not Modified`) auf neue GitHub Releases.
  * Informiert alle aktuell online befindlichen Admins (OP oder `pluginaddoncore.admin`) sofort im Chat per klickbarer SmallCaps-Nachricht mit einheitlichem `»`-Prefix & Hover-URL (1× pro neuer Version, Join-Hinweis bleibt zusätzlich aktiv).

---

## Changelog v1.4.0

### 🚀 Globaler SmartSpawner-Sell-Booster & ChestShop-Benachrichtigungen
* **Versionierung:** Plugin auf Version `1.4.0` (`+0.1.0` Minor) angehoben.
* **Globaler SmartSpawner-Sell-Booster (`GlobalSellBoostManager`):**
  * Neuer Befehl `/pac spawner boost <Multi> <Dauer>` (z. B. `1.5 2h`, `2 30m`) sowie `/pac spawner boost <status|stop>`.
  * Multipliziert temporär alle Spawner-Verkäufe global und aktualisiert geöffnete ProtocolLib-SmartSpawner-GUIs sofort live.
  * Konfigurierbare Start-/End-Broadcasts in SmallCaps und Maximal-Multiplikator in `config.yml`.
* **PhoenixShop ChestShop Offline-Verkaufsbericht & Leer-Warnung (`ChestShopNotificationManager`):**
  * Erfasst Trades während der Offline-Zeit des Shop-Besitzers persistent (`chestshop-reports.yml`) und zeigt beim Join eine kompakte SmallCaps-Zusammenfassung (Verkäufe, Ankäufe, Umsatz/Ausgaben & knappe Shops).
  * Warnt Shop-Besitzer live per SmallCaps-Nachricht (mit Cooldown & sofortigem Leer-Alert), sobald der Gesamtbestand (physisch + Zusatzseiten) unter den konfigurierbaren Schwellenwert (Standard: `64`) fällt.

---

## Changelog v1.4.1

### 🛡️ Sicherheits-, Bug- & Performance-Fixes (PhoenixShop & SmartSpawner)
* **Versionierung:** Plugin auf Version `1.4.1` (`+0.0.1` Patch) angehoben.
* **PhoenixShop – Stabiler Unified-Slot-Index & Doppelkisten-/Explosions-Schutz (`ChestShopRecord`, `ChestShopPageGuiManager`, `ChestShopBufferSynchronizer`, `ChestShopInventoryListener`):**
  * `extraSlots` werden nun stabil per Unified-Slot-Index gespeichert (`slot-format: unified`, verlustfreie automatische Migration bestehender `chestshops.yml`-Einträge), sodass sich Items beim Wechsel zwischen Einzel- und Doppelkiste nicht mehr verschieben.
  * `onBlockBreak` prüft beide Hälften einer Doppelkiste sowie die Schild-Integrität.
  * `EntityExplodeEvent` & `BlockExplodeEvent` sichern Extra-Items durch sauberes Droppen und entfernen verwaiste Shop-Einträge.
* **PhoenixShop – Debounced Async-Save (`ChestShopStorageManager`):**
  * Speichert `chestshops.yml` nicht mehr synchron bei jedem Trade, GUI-Close oder Trichter-Transfer auf dem Main-Thread, sondern erstellt nach 5 Sekunden einen YAML-Snapshot und schreibt asynchron atomar auf Disk (mit synchronem Flush in `onDisable()`).
* **SmartSpawner – Off-Hand Anti-Dupe-Guard (`SpawnerStackLimitListener`):**
  * `onPlayerInteract` prüft nun sowohl Main-Hand als auch Off-Hand (`event.getHand()` / `event.getItem()`).

---

## Changelog v1.5.0

### 🔍 Vollständiges CoreProtect-Logging für SmartSpawner
* **Versionierung:** Plugin auf Version `1.5.0` (`+0.1.0` Minor) angehoben.
* **Natives CoreProtect-Logging (`spawner/coreprotect/*`, kompatibel mit CoreProtect 22.x–25.x):**
  * **Abbauen & GUI-Entfernen (`SpawnerPlayerBreakEvent`, `SpawnerRemoveEvent`):** Loggt Spawner-Abbauten (die SmartSpawner sonst über ein gecanceltes `BlockBreakEvent` vor CoreProtect verbirgt) sowohl als Block-Entfernung (`co_block`) als auch mit exakter Stack-Stückzahl (`-N spawner` in `co_container`).
  * **Platzieren & Stacken (`SpawnerPlaceEvent`, `SpawnerStackEvent`):** Loggt Hand- und GUI-Stacking als Block-Platzierung (`co_block`) + exakte Stack-Stückzahl (`+N spawner` in `co_container`) sowie die exakte Sneak-Place-Menge ohne doppelten `co_block`-Eintrag.
  * **Alle Item-Entnahmen (`co_container`, exakt wie normale Kisten):**
    * **Einzel-/Halb-/Full-Stack-Klicks** im SmartSpawner Storage-GUI per exaktem Inventar-Diff (`InventoryDiffCalculator`, resistent gegen gleichzeitige Loot-Spawns, Cooldowns, Item-Pickups & volle Inventare).
    * **Take-All (`SpawnerTakeAllEvent`):** Loggt ausschließlich die tatsächlich ins Spielerinventar verschobenen Items (auch bei teilweise vollem Inventar).
    * **Drop-Page (`SpawnerDropAllEvent`)** & **Sell-All (`SpawnerSellEvent`)** sowie beim Komplett-Abbau ohne Auto-Sell verlorene Items.
  * **Explosionen & Interaktionen:** Loggt zerstörte Spawner-Stacks bei `SpawnerExplodeEvent` sowie GUI-Öffnungen, XP-Claims und Spawn-Egg-Wechsel (mit Debounce).
  * **Natives `/co inspect` (Rechtsklick = Item-/Container-Log, Linksklick = Block-Log):** Registriert `Material.SPAWNER` sauber in CoreProtects `BlockGroup.CONTAINERS` (konfigurierbar) und blockiert während aktivem `/co i` das Öffnen von SmartSpawner-GUIs, Stacken, Egg-Wechsel und Abbauen.
* **Konfiguration & Admin-Befehl:** Neue Sektion `spawner-coreprotect` in `config.yml` (Auto-Sync via `ConfigUtil`) und neuer Status-Befehl `/pac spawner coreprotect`.
* **Unit-Tests:** JUnit-5-Testsuite für `InventoryDiffCalculator`, `SpawnerCoreProtectConfig` und `SpawnerCoreProtectListener`-Hilfslogik ergänzt.

---

## Changelog v1.5.1

### 🏷️ Spawner-Typ-Anzeige im CoreProtect Hover-Tooltip
* **Versionierung:** Plugin auf Version `1.5.1` (`+0.0.1` Patch) angehoben.
* **Spawner-Typ-Hover-Tooltip (`SmartSpawnerReflectionBridge`, `SpawnerCoreProtectListener`):**
  * Alle in CoreProtect (`co_container`) geloggten Spawner-Stacks (`+N` / `-N spawner` bei Platzieren, Stacken, Abbauen, GUI-Entfernen & Explosionen) tragen nun nativen `DisplayName` und `Lore` (z. B. `Iron Golem Spawner` / `iron_golem_spawner` bzw. `Diamond Item Spawner` / `diamond_item_spawner` bei Item-Spawnern via PDC/`SpawnerDataDTO`).
  * Beim Hovern über `xN spawner` in `/co inspect` und `/co lookup` zeigt CoreProtect den exakten Spawner-Typ direkt an, während `/co l b:spawner` und `/co rollback` zu 100 % kompatibel bleiben.
  * Unit-Tests in `SpawnerCoreProtectTest` um Mob- und Item-Spawner-Formatierung erweitert.
