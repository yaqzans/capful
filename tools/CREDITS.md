# Where the word list comes from

`core/src/main/resources/words.txt` tells the app what everyday words and shops are for. It was made from:

- **GloVe** word meanings (Pennington, Socher and Manning, Stanford), public domain (PDDL).
- **all-MiniLM-L6-v2** (sentence-transformers), Apache License 2.0. Only its table of words, made smaller (`tools/words/intents/export.py`), so the file was changed.
- **WordNet 3.0** (Princeton University), WordNet licence. Copyright 2006 by Princeton University. All rights reserved.
- **Name Suggestion Index** (the OpenStreetMap community), BSD 3-Clause licence.

`core/src/main/resources/world.txt` knows dishes, drinks, clothes, medicines, products and places from everywhere. `tools/words/world.py` makes it from:

- **Wikidata** (its volunteers), public domain (CC0).
- **Shopify Product Taxonomy** (Shopify), MIT licence.

Only the finished lists are in the app. Nothing is downloaded while it runs, and nothing typed ever leaves the phone.

The letters in the app are **Instrument Sans** (The Instrument Sans Project Authors), SIL Open Font License 1.1.
The colours are palettes shared by the people of **COLOURlovers**.

The full licence texts are in `licenses/`.

The sounds are made by `tools/sounds/make.py`, from nothing but numbers.
