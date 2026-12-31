# DOPLNDOC

Pomocný program pro Windows (`.NET Framework 4.6.2`), který doplní údaje z CSV souboru do šablony Word (`.docx`) a volitelně hotový dokument rovnou otevře ve Wordu.

## Použití

```bat
DOPLNDOC.exe <sablona.docx> <data.csv> [vystup] [volby]
```

### Parametry
- `sablona.docx` — šablona Word obsahující značky v hranatých závorkách, např. `[zam_jmeno]` (nebo `[1]`, `[2]`, ...).
- `data.csv` — soubor s daty oddělenými středníkem `;` (první řádek = názvy značek, každý další řádek = jeden dokument).
- `vystup` *(volitelné)* — cesta k výstupnímu `.docx` souboru (pro 1 zaměstnance) nebo ke složce (pro více zaměstnanců). Pokud CSV obsahuje sloupec `soubor`, použije se název souboru z něj.

### Volby
- `-otevrit` (nebo `-o`) — po vytvoření otevře `.docx` ve Wordu.
- `-kod:auto` — automatické rozpoznání kódování (výchozí: pozná UTF-8, DOS CP852 i Windows-1250).
- `-kod:cp852` — pevně DOS Latin-2 (nejčastější v PC FAND).
- `-kod:kamen` — pevně kódování Kamenických (KEYBCS2 / PC FAND).
- `-kod:cp1250` — pevně Windows-1250.
- `-kod:utf8` — pevně UTF-8.
- `-bezhlavicky` — CSV nemá hlavičku, sloupce se doplňují do značek `[1]`, `[2]`, `[3]`, ...
- `-odd:<znak>` — ruční oddělovač sloupců (např. `-odd:,` nebo `-odd:tab`).

## Značky v šabloně `Vzor_dodatku_k_DPP_sablona.docx`

| Značka | Význam |
|---|---|
| `[cislo_dodatku]` | Číslo dodatku (hlavička i nadpis) |
| `[datum_dpp]` | Datum uzavření původní DPP (obě místa v textu) |
| `[firma_nazev]` | Název firmy / jméno OSVČ |
| `[firma_sidlo]` | Sídlo / místo podnikání |
| `[firma_ico]` | IČO zaměstnavatele |
| `[firma_zastupce]` | Zastoupený — jméno a funkce (i u podpisu; u OSVČ nechte prázdné) |
| `[zam_jmeno]` | Jméno a příjmení zaměstnance (i u podpisu) |
| `[zam_narozeni]` | Datum narození zaměstnance |
| `[zam_bydliste]` | Trvalé bydliště zaměstnance |
| `[clanek_dpp]` | Číslo článku/odstavce původní DPP |
| `[datum_do]` | Datum prodloužení (např. `31. 12. 2027`) |
| `[datum_ucinnosti]` | Datum účinnosti dodatku (např. `1. 1. 2027`) |
| `[misto]` | Město podpisu |
| `[datum_podpisu]` | Datum podpisu |

## Příklad volání z PC FAND

V PC FAND vygenerujete `DATA.CSV` pomocí `puttxt` (v kódování, které FAND používá — obvykle `cp852`, případně `kamen`) a poté spustíte `DOPLNDOC.EXE`:

```bat
DOPLNDOC.EXE C:\DPP\Vzor_dodatku_k_DPP_sablona.docx C:\DPP\DATA.CSV C:\DPP\DODATEK.DOCX -kod:cp852 -otevrit
```

Pokud vytváříte dodatek pro více zaměstnanců najednou (více řádků v `DATA.CSV`), zadejte jako 3. parametr výstupní složku (např. `C:\DPP\VYSTUP\`) a přidejte do CSV sloupec `soubor` s názvem souboru pro každého zaměstnance.
