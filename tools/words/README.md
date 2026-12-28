# How the word lists are made

These scripts make `core/src/main/resources/words.txt` and `meanings.bin`. They only have to run
again when the lists change; the app itself downloads nothing.

- `lex2.py`, `lex3.py`, `only.py`: everyday words and shops (`words.txt`), from GloVe, WordNet and
  the Name Suggestion Index.
- `meanings.py`: the map of word meanings (`meanings.bin`), 28,500 words from GloVe squeezed to 48
  numbers each. On words held back from it, it answers for 85 in 100 and is right 93 times in 100.

Data goes in `~/.cache/hishab-train`: `g.npz` (GloVe 100d as arrays `W` and `V`), `nltk_data` and `nsi/`.

`Bench` in the core tests scores the app against a public set of expense messages
(huggingface.co/datasets/razisayyed/expense-extraction-dataset). It has no licence, so it is only
used on this machine and is not part of the project.

## Learning what happened with the money

`sense.bin` is made by `TeachSense` from `sentences/` (3,440 sentences in many voices, written for
this app after `KINDS.md`) plus the phrases in the core tests. Each line is `KIND | who | sentence`.
To teach it something new, add lines there, create the file `~/.cache/hishab-train/people/teach` and run
`gradle :core:test --tests '*TeachSense'`. It prints how often it is right on sentences held back.

Last result: rules alone 57%, learned 89.5%, and 94.5% when it is sure (87% of the time). When it
isn't sure the app asks.
