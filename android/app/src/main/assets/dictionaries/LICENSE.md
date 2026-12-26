# Local Dictionaries Attribution

The word frequency lists in this directory (`es.txt` and `en.txt`) were derived from the open-source [FrequencyWords](https://github.com/hermitdave/FrequencyWords) dataset (2018 edition, OpenSubtitles corpus), licensed under **MIT** (scripts) / **CC-BY-SA-4.0** (frequency word lists).

## Processing applied
- Lowercased words only, ordered by descending frequency.
- Trimmed to the top 20,000 alphabetic words per language.
- Preserved Spanish diacritics (`á`, `é`, `í`, `ó`, `ú`, `ü`) and `ñ`.
- Filtered out punctuation, contractions, digits, and non-alphabetic entries.
- No network access is ever used by the app at runtime.
