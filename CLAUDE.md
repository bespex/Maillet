# Maillet

Ein Repository für den Desktop und Android.

| Pfad | Inhalt |
|---|---|
| `desktop/` | Tauri-App (Linux-Tray), siehe `desktop/DEVELOPMENT.md` |
| `android/` | Android-App, siehe `android/CLAUDE.md` |
| `catalog/` | Regel-Katalog; die installierte App lädt ihn von `main`, nicht verschieben |

- `TODO.md` und `ROADMAP.md` gibt es nur im Hauptordner, fürs gesamte Projekt; die Unterordner bekommen keine.
- Entscheidungen liegen je App in ihrem Ordner.
- Release-Tags: `v<Version>` Desktop, `android-v<Version>` Android. Nur der Desktop darf „latest“ sein (Updater).
- **Keine KI-Hinweise in Commits und Pull Requests** (kein `Co-Authored-By`, kein `Claude-Session`, kein
  „Generated with“). Autor: die lokale Git-Konfiguration.
