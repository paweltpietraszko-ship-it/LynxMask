"""
Generuje names_inflected.json z pelna odmiana imion dla LynxMask.

Kontekst: pierwotny plik mial tylko 199 imion — test 08.07.2026 (100 encji,
zrzut Pawla) ujawnil ze powszechne imiona jak "Bartlomiej", "Marianna",
"Malgorzata", "Elzbieta", "Szymon", "Antoni", "Maja" NIE byly maskowane
(28% ze sprawdzonej probki 46 imion brakowalo). Ten sam problem i to samo
rozwiazanie co dzisiejsza rozbudowa slownika nazwisk (surnames_top1000.json,
1000 -> 39318) — rozszerzenie do progu >=100 wystapien w oficjalnym
rejestrze PESEL/GUS (dane.gov.pl, "Lista imion wystepujacych w rejestrze
PESEL — osoby zyjace") zamiast wasko dobranej listy 199 pozycji.

Ten sam wzorzec co generate_street_forms.py / generate_surnames_full.py
(Morfeusz2 analyse+generate na pojedynczym slowie).

Wymaga: morfeusz2 (pip install morfeusz2)
Wejscie:  imiona_base.txt          - jedno imie na linie (mianownik, malymi literami)
Wyjscie:  names_inflected.json     - {"jan": ["jana", "janowi", ...], ...}

Uzycie:
  python generate_names_full.py --input imiona_base.txt --output names_inflected.json
"""

import json
import argparse
import sys

try:
    import morfeusz2
except ImportError:
    print("BLAD: morfeusz2 nie jest zainstalowany (pip install morfeusz2).")
    sys.exit(1)


def get_forms(morf, word: str) -> set:
    """Wszystkie formy fleksyjne slowa przez Morfeusz2 (analyse -> lemma -> generate),
    ten sam wzorzec co generate_street_forms.py / generate_surnames_full.py.

    BUG-LEMMA-LOWERCASE (08.07): Morfeusz2 przechowuje lematy nazw wlasnych
    Z WIELKIEJ LITERY ("Bartlomiej") - morf.generate() na lowercased lemacie
    czesto zwraca 0-1 forme zamiast pelnej odmiany. Lemat NIE MOZE byc
    lowercased przed generate() - tylko WYNIKOWE formy sa lowercased."""
    forms = set()
    lemmas = set()
    for interp in morf.analyse(word):
        triple = interp[2]
        lemma = triple[1].split(":")[0]
        lemmas.add(lemma)
    if not lemmas:
        lemmas.add(word)
    for lemma in lemmas:
        for item in morf.generate(lemma):
            orth = item[0].lower()
            if len(orth) >= 2:
                forms.add(orth)
    return forms


def process(input_file: str, output_file: str):
    print(f"Wczytuję imiona bazowe z: {input_file}")
    with open(input_file, encoding="utf-8") as f:
        base_names = [l.strip().lower() for l in f if l.strip()]
    print(f"Imion do przetworzenia: {len(base_names)}")

    print("Inicjalizuję Morfeusz2...")
    morf = morfeusz2.Morfeusz()

    result = {}
    for i, name in enumerate(base_names):
        if i % 500 == 0:
            print(f"  {i}/{len(base_names)}...")
        forms = get_forms(morf, name)
        forms.discard(name)
        result[name] = sorted(forms)

    print(f"Zapisuję {len(result)} kluczy do: {output_file}")
    with open(output_file, "w", encoding="utf-8") as f:
        json.dump(result, f, ensure_ascii=False, indent=2)
    print("Gotowe.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", default="imiona_base.txt")
    parser.add_argument("--output", default="names_inflected.json")
    args = parser.parse_args()
    process(args.input, args.output)
