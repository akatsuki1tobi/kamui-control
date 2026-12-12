# Roadmap: a remote for every home

**Goal:** more working remotes, for more of the world, in a database anyone can use.

## Where we start

The app ships 1,997 public-domain remotes, but they are uneven. Samsung, LG and Sony have dozens of models each.
From a list of 38 brands that we picked for this project in Brazil, the rest of Latin America, India, Africa and
Southeast Asia (`remotes/wanted.txt`), only **5 have a recorded code** under their own name. Philco, Semp and
Multilaser TVs, common in Brazil, have none. Run `python -I tools/coverage.py` for the current number.

Some of these devices may already work with another brand's code. Finding out which ones is part of the work.

## Six months

These are goals, not promises: they depend on people with the real devices.

| Month | Work | How we will know |
|---|---|---|
| 1 | Converter from IRremoteESP8266 captures to `.ir`, so a cheap receiver is enough to contribute | A person who is not the author adds a remote with it |
| 1-2 | App in English and Spanish (today it is only in Portuguese) | Every screen translated, language follows the phone |
| 2-3 | Find "sister" brands: which existing codes also work on the wanted brands | 10 wanted brands covered, up from 5 |
| 3-4 | More air-conditioner protocols, tested on real units | 3 new protocols; 10 reports from real units |
| 5-6 | Remotes from contributors in each wanted region | 20 wanted brands covered; 100 test reports |
| Always | Offer every new remote to Flipper-IRDB, also CC0 | Links to the pull requests below |

## Progress

Nothing yet. Numbers will be added here as they happen, including goals we miss.
