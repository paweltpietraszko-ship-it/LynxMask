"""
Generuje surnames_top1000.json (nazwa historyczna, zawartosc rozszerzona do progu
>=100 wystapien w rejestrze PESEL/GUS) z pelna odmiana nazwisk dla LynxMask.

Kontekst: pierwotny plik mial 1000 najczestszych nazwisk. Zadanie 08.07.2026
(zwalidowane empirycznie na PoliMorf/Morfologik, patrz memory Claude) rozszerza
baze do wszystkich nazwisk z licznikiem >=100 osob w oficjalnym rejestrze PESEL
(dane.gov.pl, "Nazwiska wystepujace w rejestrze PESEL") - ok. 39 tys. bazowych
nazwisk zamiast 1000.

Ten sam wzorzec co generate_street_forms.py (Morfeusz2 analyse+generate na
pojedynczym slowie). Formy zenskie rodziny -ski/-cki/-dzki dogenerowuje sam
Kotlin w runtime (LookupTables.generateFeminineVariants) - tu generujemy
WYLACZNIE to co zwroci Morfeusz2 dla podanej formy bazowej (analogicznie do
oryginalnego pliku, ktory tez nie mial jawnych "-ska" form dla tej rodziny).

Wymaga: morfeusz2 (pip install morfeusz2)
Wejscie:  surnames_base.txt      - jedno nazwisko na linie (mianownik, malymi literami)
Wyjscie:  surnames_top1000.json - {"nowak": ["nowaka", "nowakowi", ...], ...}

Uzycie:
  python generate_surnames_full.py --input surnames_base.txt --output surnames_top1000.json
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
    ten sam wzorzec co generate_street_forms.py.

    BUG-LEMMA-LOWERCASE (08.07, znaleziony przy generowaniu imion): Morfeusz2
    przechowuje lematy nazw wlasnych Z WIELKIEJ LITERY ("Bartlomiej", nie
    "bartlomiej") - morf.generate() na lowercased lemacie czesto zwraca 0 albo
    1 forme zamiast pelnej odmiany (12x mniej form w probce nazwisk). Lemat
    NIE MOZE byc lowercased przed generate() - tylko WYNIKOWE formy sa
    lowercased (orth.lower() ponizej), tak jak w calej reszcie projektu."""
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
    print(f"Wczytuję nazwiska bazowe z: {input_file}")
    with open(input_file, encoding="utf-8") as f:
        base_names = [l.strip().lower() for l in f if l.strip()]
    print(f"Nazwisk do przetworzenia: {len(base_names)}")

    print("Inicjalizuję Morfeusz2...")
    morf = morfeusz2.Morfeusz()

    result = {}
    for i, name in enumerate(base_names):
        if i % 2000 == 0:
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
    parser.add_argument("--input", default="surnames_base.txt")
    parser.add_argument("--output", default="surnames_top1000.json")
    args = parser.parse_args()
    process(args.input, args.output)
