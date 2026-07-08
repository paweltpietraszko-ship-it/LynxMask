package com.lynxmask.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * LookupTables.kt
 *
 * Ładuje z app/src/main/assets/:
 *   names_inflected.json    — odmienione formy imion (Morfeusz2). Od 08.07.2026
 *                             rozszerzone z 199 do ~3610 imion (rejestr PESEL/GUS,
 *                             próg >=100 wystąpień) — generate_names_full.py.
 *   surnames_top1000.json   — nazwa historyczna (pierwotnie top 1000), od 08.07.2026
 *                             rozszerzone do WSZYSTKICH nazwisk z rejestru PESEL/GUS
 *                             z licznikiem >=100 osób (~39k) + formy żeńskie -ski/-cki/-dzki
 *                             generowane programowo. generate_surnames_full.py.
 *   surname_roots.json      — rdzenie nazwisk (>=5 znaków, potwierdzone w >=3 realnych
 *                             nazwiskach z rejestru) do heurystyki rdzeń+sufiks
 *                             (Warstwa 3, NameEngine — łapie NOWE kombinacje spoza słownika,
 *                             nawet nazwiska nigdzie niekatalogowane). Zwalidowane na
 *                             PoliMorf/Morfologik 08.07.2026 — patrz memory Claude.
 *   surname_suffixes.json   — znane polskie sufiksy nazwiskotwórcze (ski/cki/dzki/owicz/
 *                             czyk/ak/uk itd.) używane razem z surname_roots.json.
 *   street_names.json       — top 8000 nazw ulic z GUS TERYT (bez prefiksu ul./al.)
 *
 * Każdy set jest automatycznie rozszerzany o wersje bez diakrytyk —
 * "szymański" i "szymanski" trafią w ten sam token.
 * Zero zmian w JSON, zero kosztu wydajnościowego (HashSet.contains = O(1)).
 *
 * Wywołaj LookupTables.initialize(context) przed pierwszym pseudonymize().
 *
 * Zmiany v1.1 (sesja 7):
 *   - LOG-FIX: loadFormsFromAsset loguje nazwę pliku przy błędzie — debugging
 *   - INIT-FIX: _initialized = true TYLKO gdy names i surnames załadowane;
 *               wcześniej true nawet gdy wszystkie pliki zwróciły emptySet()
 *
 * Zmiany v1.2 (sesja 9):
 *   - initializeForTesting() — inicjalizacja bez Context dla testów JVM (src/test/)
 *   - resetForTesting() — czysty stan między testami
 */
object LookupTables {

    private var _namesForms: Set<String> = emptySet()
    private var _surnamesForms: Set<String> = emptySet()
    private var _streetForms: Set<String> = emptySet()
    private var _cityForms: Set<String> = emptySet()
    private var _medForms: Set<String> = emptySet()
    private var _citySurnameOverlap: Set<String> = emptySet()
    private var _surnameRoots: Set<String> = emptySet()
    private var _surnameSuffixes: Set<String> = emptySet()
    private var _initialized = false

    val initialized: Boolean get() = _initialized
    val namesForms: Set<String> get() = _namesForms
    val surnamesForms: Set<String> get() = _surnamesForms
    val streetForms: Set<String> get() = _streetForms
    val cityForms: Set<String> get() = _cityForms
    val medForms: Set<String> get() = _medForms
    // Warstwa 2 (rdzeń+sufiks, 08.07): patrz NameEngine.applySurnameRootSuffix.
    val surnameRoots: Set<String> get() = _surnameRoots
    val surnameSuffixes: Set<String> get() = _surnameSuffixes

    // BUG-GORA-OSOBA-FIX (04.07): słowa będące jednocześnie drugim członem dwuwyrazowej
    // nazwy miejscowości (np. "Góra" w "Zielona Góra"/"Jelenia Góra") i nazwiskiem z
    // top-1000 — chroni CAŁĄ tę klasę (44 słowa) w NameEngine.isOnWhiteList() przed regułą
    // "samo nazwisko", bez poszerzania sprawdzania na cały (bardzo duży) cityForms, co
    // obniżyłoby recall OSOBA dla zwykłych nazwisk gdzie indziej. Wygenerowane programowo —
    // patrz generate_city_surname_overlap.py, uruchomić ponownie gdy zmienią się źródłowe
    // słowniki (cities_forms.json / surnames_top1000.json), nie utrzymywać ręcznie.
    val citySurnameOverlap: Set<String> get() = _citySurnameOverlap

    fun initialize(context: Context) {
        if (_initialized) return
        val names = loadFormsFromAsset(context, "names_inflected.json")
        val baseSurnames = loadFormsFromAsset(context, "surnames_top1000.json")
        val streets = loadFormsFromAsset(context, "street_names.json")
        val cities = loadFlatListFromAsset(context, "cities_forms.json") { s ->
            s.length >= 4 && s.none { it.isDigit() }
        }
        val med = loadFlatListFromAsset(context, "medical_facilities.json")
        val overlap = loadFlatListFromAsset(context, "city_surname_overlap.json")
        val roots = loadFlatListFromAsset(context, "surname_roots.json")
        val suffixes = loadFlatListFromAsset(context, "surname_suffixes.json")

        _namesForms    = names.withAsciiVariants()
        _surnamesForms = (baseSurnames + generateFeminineVariants(baseSurnames)).withAsciiVariants()
        _streetForms   = streets.withAsciiVariants()
        _cityForms     = cities.withAsciiVariants()
        _medForms      = med.withAsciiVariants()
        _citySurnameOverlap = overlap.withAsciiVariants()
        _surnameRoots    = roots.withAsciiVariants()
        _surnameSuffixes = suffixes.withAsciiVariants()

        // INIT-FIX v1.1: initialized tylko gdy krytyczne pliki załadowane.
        // Street/city/med mogą być puste (degrades gracefully). Names+surnames puste = silnik ślepy.
        _initialized  = _namesForms.isNotEmpty() && _surnamesForms.isNotEmpty()

        if (BuildConfig.DEBUG) android.util.Log.d("LookupTables",
            "Załadowano: ${_namesForms.size} form imion, " +
            "${_surnamesForms.size} form nazwisk, " +
            "${_streetForms.size} nazw ulic, " +
            "${_cityForms.size} form miast, " +
            "${_medForms.size} terminów medycznych, " +
            "${_citySurnameOverlap.size} słów na przecięciu miast/nazwisk (z wariantami ASCII)."
        )
    }

    /**
     * Inicjalizacja do testów jednostkowych na JVM (src/test/).
     * Nie wymaga Context ani plików assets — testy chodzą bez urządzenia.
     * Wywołaj w @Before każdej klasy testowej silnika.
     *
     * Wstrzykuje minimalny słownik wystarczający do testów.
     * Rozszerz parametry jeśli test wymaga specyficznych form.
     */
    @Suppress("unused")
    fun initializeForTesting(
        names: Set<String> = setOf(
            "jan", "jana", "janowi", "janie",
            "anna", "anny", "annie", "anną",
            "piotr", "piotra", "piotrowi",
            "maria", "marię", "marii",
            "adam", "adama", "adamowi",
            "katarzyna", "katarzyny", "katarzynie"
        ),
        surnames: Set<String> = setOf(
            "kowalski", "kowalskiego", "kowalskiemu", "kowalskim",
            "kowalska", "kowalskiej", "kowalską",
            "nowak", "nowaka", "nowakowi",
            "malinowski", "malinowskiego", "malinowska",
            "wiśniewski", "wiśniewska", "wiśniewskiej",
            "szymański", "szymańska", "szymańskiego"
        ),
        streets: Set<String> = setOf(
            "lipowa", "lipowej", "lipową",
            "marszałkowska", "marszałkowskiej",
            "długa", "długiej", "krótka", "krótkiej",
            "słoneczna", "słonecznej"
        ),
        cities: Set<String> = setOf(
            "warszawa", "krakow", "gdansk", "wroclaw", "poznan",
            "lodz", "katowice", "lublin", "bydgoszcz", "gdynia"
        ),
        med: Set<String> = setOf(
            "szpital", "klinika", "przychodnia", "poradnia", "ambulatorium"
        ),
        citySurnameOverlap: Set<String> = setOf("góra", "górka", "górny", "róg", "kępa"),
        surnameRoots: Set<String> = setOf("pietr", "kowal", "nowak", "malin", "wisni"),
        surnameSuffixes: Set<String> = setOf("ski", "ska", "owicz", "czyk", "ak", "uk", "ec")
    ) {
        _namesForms    = names
        _surnamesForms = surnames
        _streetForms   = streets
        _cityForms     = cities
        _medForms      = med
        _citySurnameOverlap = citySurnameOverlap
        _surnameRoots    = surnameRoots
        _surnameSuffixes = surnameSuffixes
        _initialized   = true
        resetRegexCache()
    }

    /** Ładuje pełny słownik z classpath (src/test/resources/) — dla unit testów na JVM. */
    @Suppress("unused")
    fun initializeFromClasspath() {
        if (_initialized) return
        val names    = loadFormsFromClasspath("names_inflected.json")
        val surnames = loadFormsFromClasspath("surnames_top1000.json")
        val streets  = loadFormsFromClasspath("street_names.json")
        val cities   = loadFlatListFromClasspath("cities_forms.json") { s ->
            s.length >= 4 && s.none { it.isDigit() }
        }
        val med      = loadFlatListFromClasspath("medical_facilities.json")
        val overlap  = loadFlatListFromClasspath("city_surname_overlap.json")
        val roots    = loadFlatListFromClasspath("surname_roots.json")
        val suffixes = loadFlatListFromClasspath("surname_suffixes.json")
        _namesForms    = names.withAsciiVariants()
        _surnamesForms = (surnames + generateFeminineVariants(surnames)).withAsciiVariants()
        _streetForms   = streets.withAsciiVariants()
        _cityForms     = cities.withAsciiVariants()
        _medForms      = med.withAsciiVariants()
        _citySurnameOverlap = overlap.withAsciiVariants()
        _surnameRoots    = roots.withAsciiVariants()
        _surnameSuffixes = suffixes.withAsciiVariants()
        _initialized   = _namesForms.isNotEmpty() && _surnamesForms.isNotEmpty()
        if (_initialized) resetRegexCache()
    }

    private fun loadFormsFromClasspath(filename: String): Set<String> {
        return try {
            val text = LookupTables::class.java.classLoader
                ?.getResourceAsStream(filename)?.bufferedReader()?.readText()
                ?: return emptySet()
            val obj = org.json.JSONObject(text)
            val forms = mutableSetOf<String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                forms.add(key)
                val arr = obj.getJSONArray(key)
                for (i in 0 until arr.length()) {
                    val f = arr.getString(i)
                    if (f.length >= 2) forms.add(f)
                }
            }
            forms
        } catch (e: Exception) { emptySet() }
    }

    /** Resetuje stan — używany między testami jeśli potrzeba czystego slate. */
    @Suppress("unused")
    fun resetForTesting() {
        _namesForms    = emptySet()
        _surnamesForms = emptySet()
        _streetForms   = emptySet()
        _cityForms     = emptySet()
        _medForms      = emptySet()
        _citySurnameOverlap = emptySet()
        _surnameRoots    = emptySet()
        _surnameSuffixes = emptySet()
        _initialized   = false
        resetRegexCache()
    }

    // Rozszerza set o wersje bez polskich znaków diakrytycznych.
    // "krakowskie przedmieście" → dodaje też "krakowskie przedmiescie".
    // Oryginalne formy zostają — matching działa w obie strony.
    private fun Set<String>.withAsciiVariants(): Set<String> {
        val ascii = mapNotNull { form ->
            val stripped = stripDiacritics(form)
            if (stripped != form) stripped else null   // dodaj tylko jeśli różni się
        }
        return this + ascii
    }

    private fun stripDiacritics(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            // Ł/ł ma kreską (stroke, U+0141/U+0142) — nie jest combining mark,
            // NFD jej nie rozkłada. Ręczna konwersja żeby "łukasz" → "lukasz".
            .replace('ł', 'l').replace('Ł', 'L')

    private fun loadFlatListFromAsset(
        context: Context,
        filename: String,
        filter: (String) -> Boolean = { true }
    ): Set<String> {
        return try {
            val json = context.assets.open(filename).bufferedReader().readText()
            val arr = org.json.JSONArray(json)
            val forms = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val s = arr.getString(i).lowercase()
                if (filter(s)) forms.add(s)
            }
            forms
        } catch (e: Exception) {
            android.util.Log.e("LookupTables", "Błąd ładowania $filename: ${e.message}")
            emptySet()
        }
    }

    private fun loadFlatListFromClasspath(
        filename: String,
        filter: (String) -> Boolean = { true }
    ): Set<String> {
        return try {
            val text = LookupTables::class.java.classLoader
                ?.getResourceAsStream(filename)?.bufferedReader()?.readText()
                ?: return emptySet()
            val arr = org.json.JSONArray(text)
            val forms = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val s = arr.getString(i).lowercase()
                if (filter(s)) forms.add(s)
            }
            forms
        } catch (e: Exception) { emptySet() }
    }

    private fun loadFormsFromAsset(context: Context, filename: String): Set<String> {
        return try {
            val json = context.assets.open(filename).bufferedReader().readText()
            val obj = JSONObject(json)
            val forms = mutableSetOf<String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                forms.add(key)
                val arr = obj.getJSONArray(key)
                for (i in 0 until arr.length()) {
                    val f = arr.getString(i)
                    if (f.length >= 2) forms.add(f)
                }
            }
            forms
        } catch (e: Exception) {
            // LOG-FIX v1.1: loguj nazwę pliku żeby wiedzieć co nie załadowało się
            android.util.Log.e("LookupTables", "Błąd ładowania $filename: ${e.message}")
            emptySet()
        }
    }

    private fun generateFeminineVariants(forms: Set<String>): Set<String> {
        val feminine = mutableSetOf<String>()
        val replacements = listOf(
            "skiego"  to "skiej",  "skiemu" to "skiej",  "skimi"  to "skimi",
            "skich"   to "skich",  "skim"   to "ską",    "scy"    to "skie",
            "ski"     to "ska",    "ckiego" to "ckiej",  "ckiemu" to "ckiej",
            "ckich"   to "ckich",  "ckim"   to "cką",    "ccy"    to "ckie",
            "cki"     to "cka",    "dzkiego" to "dzkiej","dzkiemu" to "dzkiej",
            "dzkich"  to "dzkich", "dzkim"  to "dzką",   "dzcy"   to "dzkie",
            "dzki"    to "dzka"
        )
        for (form in forms) {
            for ((mEnd, fEnd) in replacements) {
                if (form.endsWith(mEnd)) {
                    val fForm = form.dropLast(mEnd.length) + fEnd
                    if (fForm != form) feminine.add(fForm)
                    break
                }
            }
        }
        return feminine
    }
}
