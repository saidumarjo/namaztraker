# Word times

`app/src/main/assets/quran/words.json` holds the start of every word in the recitation of Mahmoud Khalil Al-Husary
(everyayah.com, `Husary_64kbps`), so that one word can be played after the recitation check.

Source: [quran-align](https://github.com/cpfair/quran-align), Creative Commons Attribution 4.0. The numbers were
only packed into a smaller form (hundredths of a second, differences) by `pack.py`:

    python3 pack.py Husary_64kbps.json app/src/main/assets/quran/text.json words.json lens.json

`lens.json` is the list of the number of ayahs in each of the 114 suras.
