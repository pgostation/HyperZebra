# HyperZebra user interface languages

HyperZebra is written in English. Each other language is a [gettext](https://www.gnu.org/software/gettext/manual/html_node/PO-Files.html)
catalog in this folder, named with the language's BCP 47 tag:

| File | Language |
|---|---|
| `ja.po` | Japanese (日本語) |
| `es.po` | Spanish (Español) |
| `zh-Hans.po` | Simplified Chinese (简体中文) |
| `zh-Hant.po` | Traditional Chinese (繁體中文) |
| `fr.po` | French (Français) |
| `de.po` | German (Deutsch) |
| `pt.po` | Portuguese (Português) |
| `ko.po` | Korean (한국어) |
| `it.po` | Italian (Italiano) |
| `HyperZebra.pot` | The template: every text there is to translate (no language) |

Each entry maps the English text the program shows (`msgid`) to its translation (`msgstr`). If a text has no
translation, or its `msgstr` is empty, HyperZebra shows the English text.

```po
msgctxt "menu"
msgid "Open Stack…"
msgstr "Ouvrir une pile…"

msgid "Importing \"{0}\"…"
msgstr "Importation de « {0} »…"
```

* `msgctxt` keeps apart the same English word used in two places: `"menu"` for menu items and tool names, no context
  for dialogs, panels and messages, `"help"` for the help topics.
* `{0}`, `{1}`… (and the older `%1`, `%s`, `%d`) stand for values put into the text (a name, a number). Keep each of them
  in the translation. With `{0}` you can put the value wherever your language needs it.
* `\n` is a line break. `…` at the end of a menu item means that the item opens a dialog. Keep it.
* Entries marked `#, fuzzy` are not used (this is the same as gettext).

## Adding a language

1. Make the catalog from the template. Use the tag of the new language, such as `nl`, `sv` or `pt-BR`.
   For example, to add Dutch:
   ```bash
   tools/i18n/i18n.sh update nl
   ```
   You can also copy `HyperZebra.pot` to `nl.po` and set `"Language: nl\n"` in its header.
2. Translate the `msgstr` lines. You can use a text editor or a PO editor (Poedit, Weblate, Lokalize...). You do not
   need to translate everything at once.
3. Build. `build.sh` puts `lang/*.po` into the jar. The language is then in Settings > Language. Its name is the
   language's own name (from Java's locale data). To use another name, add `"X-Language-Name: ...\n"` to the header.

You can also try a catalog without building. Put it in the `Languages` folder of HyperZebra's state folder
(`~/Library/Application Support/HyperZebra/Languages` on macOS, `%LOCALAPPDATA%\HyperZebra\Languages` on Windows,
`~/.local/state/HyperZebra/Languages` on Linux), then start HyperZebra again. A catalog there adds a language. It can
also replace some texts of a built-in language. To start in a language once, without changing the setting:
`-Dhz.language=fr`.

A regional catalog, such as `pt-BR.po`, needs only the texts that are different from `pt.po`. Other texts come from
`pt.po`, then from English. When no language is chosen, HyperZebra uses the language of the OS, or the nearest one it
has a catalog for. If it has none, it uses English.

Chinese regional settings select the appropriate writing system: `zh-CN` and `zh-SG` use `zh-Hans`, while `zh-TW`,
`zh-HK` and `zh-MO` use `zh-Hant`. An explicitly chosen script takes precedence over the region.
The eight additional catalogs started with on-device machine translation and reviewed menu terminology.
HyperZebraTalk syntax, executable help examples and substitution placeholders are kept unchanged.

## Keeping catalogs up to date

```bash
tools/i18n/i18n.sh pot          # remake HyperZebra.pot after texts were added or changed
tools/i18n/i18n.sh update fr    # add new texts to fr.po; texts no longer used move to the end as #~ entries
tools/i18n/i18n.sh status       # how much of each catalog is translated, and mistakes such as a missing {0}
```

`test.sh` checks that the catalogs are well formed and that `HyperZebra.pot` is up to date.

## For developers

* Write the English text in the code and get it through the catalog:
  * `International.t("Text")` or `International.t("Text with {0}", value)` for dialogs, panels and messages.
  * `PCARD.pc.intl.getText("Item")` for menu items and tool names (context `"menu"`).
  * `International.tc("context", "Text")` for a text with its own context.
  * Never choose a text with a test such as `japanese ? "…" : "…"`. Use `International.uses("ja")` only for behaviour
    that is not text, for example a default font.
* When you add a text, add its Japanese to `ja.po`. Then run `tools/i18n/i18n.sh pot`. The template takes its texts from
  `ja.po` and from the literal texts that the sources pass to the calls above.
* The UI language is a tag (`PCARD.language`, `PCARD.pc.lang`: `"en"`, `"ja"`...). Scripts still see `the systemLang`
  as the English name, for example `"Japanese"`. This name is different from the System language of an emulated Mac
  program, which is set per application in the launcher.
* HyperZebraTalk errors use `new xTalkException("English {0}", value)`. The constructor looks up the entire message in
  the catalog before substituting values. Add its Japanese to `ja.po`; the template also finds literal exception texts.
  When propagating an exception, use `new xTalkException(cause)` to preserve its English identity and translated text.
  Interpreter decisions must not depend on the translated message. Error details are displayed in every UI language.
