using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;

namespace DoplnDoc
{
    public sealed class Nastaveni
    {
        public string SablonaCesta { get; set; }
        public string CsvCesta { get; set; }
        public string VystupCesta { get; set; }
        public string Kodovani { get; set; } = "auto";
        public bool Otevrit { get; set; }
        public bool BezHlavicky { get; set; }
        public char? Oddelovac { get; set; }
        public bool Napoveda { get; set; }
    }

    public static class Aplikace
    {
        private const int MaxOtevrenychSouboru = 10;

        public static int Spust(string[] args, TextWriter vystup, TextWriter chyba, Action<string> otevriSoubor = null)
        {
            if (otevriSoubor == null)
                otevriSoubor = OtevriVeVychoziAplikaci;

            Nastaveni nast;
            string chybaArgs;
            if (!ParsujArgumenty(args, out nast, out chybaArgs))
            {
                chyba.WriteLine("Chyba: " + chybaArgs);
                chyba.WriteLine("Pouziti: DOPLNDOC.exe <sablona.docx> <data.csv> [vystup] [-otevrit] [-kod:auto|cp852|cp1250|utf8|kamen]");
                return 1;
            }

            if (nast.Napoveda)
            {
                VypisNapovedu(vystup);
                return 0;
            }

            if (!File.Exists(nast.SablonaCesta))
            {
                chyba.WriteLine("Chyba: Sablona neexistuje: " + nast.SablonaCesta);
                return 1;
            }

            if (!File.Exists(nast.CsvCesta))
            {
                chyba.WriteLine("Chyba: Soubor s daty neexistuje: " + nast.CsvCesta);
                return 1;
            }

            try
            {
                CsvData data = CsvCtecka.NactiSoubor(nast.CsvCesta, nast.Kodovani, nast.BezHlavicky, nast.Oddelovac);
                if (data.Radky.Count == 0)
                {
                    chyba.WriteLine("Chyba: CSV soubor neobsahuje zadne datove radky.");
                    return 1;
                }

                var vytvorene = new List<string>();
                var pouziteCesty = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
                for (int i = 0; i < data.Radky.Count; i++)
                {
                    var radek = data.Radky[i];
                    string cil = ZajistiUnikatniCestu(
                        UrciVystupniCestu(nast, radek, i + 1, data.Radky.Count),
                        pouziteCesty);
                    int pocet = DocxDoplnovac.DoplnDokument(nast.SablonaCesta, cil, radek);
                    vytvorene.Add(cil);
                    vystup.WriteLine("Vytvoreno: " + cil + " (nahrazeno poli: " + pocet + ")");
                }

                if (nast.Otevrit)
                {
                    int limit = vytvorene.Count;
                    if (limit > MaxOtevrenychSouboru)
                    {
                        chyba.WriteLine("Upozorneni: Vytvoreno " + vytvorene.Count + " souboru, oteviram prvnich " + MaxOtevrenychSouboru + ".");
                        limit = MaxOtevrenychSouboru;
                    }
                    for (int i = 0; i < limit; i++)
                    {
                        otevriSoubor(vytvorene[i]);
                    }
                }

                return 0;
            }
            catch (ArgumentException ex)
            {
                chyba.WriteLine("Chyba: " + ex.Message);
                return 1;
            }
            catch (Exception ex)
            {
                chyba.WriteLine("Chyba pri zpracovani: " + ex.Message);
                return 2;
            }
        }

        public static bool ParsujArgumenty(string[] args, out Nastaveni nast, out string chyba)
        {
            nast = new Nastaveni();
            chyba = null;

            if (args == null || args.Length == 0)
            {
                nast.Napoveda = true;
                return true;
            }

            var pozicni = new List<string>();
            foreach (string raw in args)
            {
                if (string.IsNullOrEmpty(raw)) continue;

                string a = raw.Trim();
                if (JePrepinac(a))
                {
                    string p = a.TrimStart('-', '/').ToLowerInvariant();
                    if (p == "?" || p == "h" || p == "help" || p == "napoveda")
                    {
                        nast.Napoveda = true;
                        return true;
                    }
                    if (p == "o" || p == "otevrit" || p == "open")
                    {
                        nast.Otevrit = true;
                        continue;
                    }
                    if (p == "bezhlavicky" || p == "bh")
                    {
                        nast.BezHlavicky = true;
                        continue;
                    }
                    if (p.StartsWith("kod:") || p.StartsWith("kod="))
                    {
                        nast.Kodovani = p.Substring(4).Trim();
                        continue;
                    }
                    if (p.StartsWith("odd:") || p.StartsWith("odd="))
                    {
                        string hod = a.Substring(a.IndexOfAny(new[] { ':', '=' }) + 1);
                        if (hod.Equals("tab", StringComparison.OrdinalIgnoreCase))
                        {
                            nast.Oddelovac = '\t';
                        }
                        else if (hod.Length == 1)
                        {
                            nast.Oddelovac = hod[0];
                        }
                        else
                        {
                            chyba = "Neplatny oddelovac: " + hod;
                            return false;
                        }
                        continue;
                    }

                    chyba = "Neznamy prepinac: " + a;
                    return false;
                }
                else
                {
                    pozicni.Add(a);
                }
            }

            if (pozicni.Count < 2)
            {
                chyba = "Je potreba zadat sablonu (.docx) a datovy soubor (.csv).";
                return false;
            }
            if (pozicni.Count > 3)
            {
                chyba = "Prilis mnoho parametru.";
                return false;
            }

            nast.SablonaCesta = pozicni[0];
            nast.CsvCesta = pozicni[1];
            if (pozicni.Count == 3)
                nast.VystupCesta = pozicni[2];

            return true;
        }

        private static bool JePrepinac(string arg)
        {
            if (arg.StartsWith("-")) return true;
            // '/' bereme jako prepinac jen kdyz nejde o cestu s lomitkem uvnitr
            if (arg.StartsWith("/") && arg.IndexOf('/', 1) < 0 && arg.IndexOf('\\') < 0)
                return true;
            return false;
        }

        public static string UrciVystupniCestu(Nastaveni nast, Dictionary<string, string> radek, int poradi, int celkemRadku)
        {
            string nazevZeSloupce;
            bool maSloupecSoubor = radek.TryGetValue("soubor", out nazevZeSloupce) && !string.IsNullOrWhiteSpace(nazevZeSloupce);

            string zakladSablony = Path.GetFileNameWithoutExtension(nast.SablonaCesta);
            string vychoziSlozka = Path.GetDirectoryName(Path.GetFullPath(nast.CsvCesta));
            if (string.IsNullOrEmpty(vychoziSlozka))
                vychoziSlozka = Directory.GetCurrentDirectory();

            if (maSloupecSoubor)
            {
                string jmeno = OcistiNazevSouboru(nazevZeSloupce.Trim());
                if (string.IsNullOrWhiteSpace(jmeno) || jmeno == "." || jmeno == "..")
                    jmeno = zakladSablony + "_" + poradi;
                if (!jmeno.EndsWith(".docx", StringComparison.OrdinalIgnoreCase))
                    jmeno += ".docx";

                string cilovaSlozka = vychoziSlozka;
                if (!string.IsNullOrWhiteSpace(nast.VystupCesta))
                {
                    if (nast.VystupCesta.EndsWith(".docx", StringComparison.OrdinalIgnoreCase))
                    {
                        string d = Path.GetDirectoryName(Path.GetFullPath(nast.VystupCesta));
                        if (!string.IsNullOrEmpty(d)) cilovaSlozka = d;
                    }
                    else
                    {
                        cilovaSlozka = nast.VystupCesta;
                    }
                }
                return Path.Combine(cilovaSlozka, jmeno);
            }

            if (!string.IsNullOrWhiteSpace(nast.VystupCesta))
            {
                if (nast.VystupCesta.EndsWith(".docx", StringComparison.OrdinalIgnoreCase))
                {
                    if (celkemRadku == 1)
                        return nast.VystupCesta;

                    string d = Path.GetDirectoryName(Path.GetFullPath(nast.VystupCesta));
                    string n = Path.GetFileNameWithoutExtension(nast.VystupCesta);
                    return Path.Combine(d, n + "_" + poradi + ".docx");
                }
                else
                {
                    string jmeno = celkemRadku == 1
                        ? zakladSablony + "_vystup.docx"
                        : zakladSablony + "_" + poradi + ".docx";
                    return Path.Combine(nast.VystupCesta, jmeno);
                }
            }

            string vychoziJmeno = celkemRadku == 1
                ? zakladSablony + "_vystup.docx"
                : zakladSablony + "_" + poradi + ".docx";
            return Path.Combine(vychoziSlozka, vychoziJmeno);
        }

        private static string ZajistiUnikatniCestu(string cesta, HashSet<string> pouziteCesty)
        {
            string plna = Path.GetFullPath(cesta);
            if (pouziteCesty.Add(plna))
                return cesta;

            string slozka = Path.GetDirectoryName(plna);
            string nazev = Path.GetFileNameWithoutExtension(plna);
            string pripona = Path.GetExtension(plna);
            int cislo = 2;
            while (true)
            {
                string kandidat = Path.Combine(slozka, nazev + "_" + cislo + pripona);
                if (pouziteCesty.Add(Path.GetFullPath(kandidat)))
                    return kandidat;
                cislo++;
            }
        }

        private static string OcistiNazevSouboru(string nazev)
        {
            char[] zakazane = Path.GetInvalidFileNameChars();
            foreach (char c in zakazane)
            {
                nazev = nazev.Replace(c, '_');
            }
            nazev = nazev.Replace('/', '_').Replace('\\', '_').Replace(':', '_');
            return nazev;
        }

        private static void OtevriVeVychoziAplikaci(string cesta)
        {
            var psi = new ProcessStartInfo(Path.GetFullPath(cesta))
            {
                UseShellExecute = true
            };
            Process.Start(psi);
        }

        private static void VypisNapovedu(TextWriter w)
        {
            w.WriteLine("DOPLNDOC - doplneni udaju z CSV do sablony Word (.docx)");
            w.WriteLine();
            w.WriteLine("Pouziti:");
            w.WriteLine("  DOPLNDOC.exe <sablona.docx> <data.csv> [vystup] [volby]");
            w.WriteLine();
            w.WriteLine("Parametry:");
            w.WriteLine("  sablona.docx  Sablona Word se znackami typu [zam_jmeno] nebo [1]");
            w.WriteLine("  data.csv      CSV soubor s daty (oddelovac ; nebo ,)");
            w.WriteLine("  vystup        Cilovy .docx soubor nebo slozka (volitelne)");
            w.WriteLine();
            w.WriteLine("Volby:");
            w.WriteLine("  -otevrit, -o         Otevre vytvoreny .docx ve Wordu");
            w.WriteLine("  -kod:auto            Automaticke rozpoznani kodovani (vychozi)");
            w.WriteLine("  -kod:cp852           Kodovani DOS Latin-2 (PC FAND)");
            w.WriteLine("  -kod:kamen           Kodovani Kamenickych (PC FAND / KEYBCS2)");
            w.WriteLine("  -kod:cp1250          Kodovani Windows-1250");
            w.WriteLine("  -kod:utf8            Kodovani UTF-8");
            w.WriteLine("  -bezhlavicky         CSV nema hlavicku, sloupce jsou [1], [2], ...");
            w.WriteLine("  -odd:<znak>          Rucni oddelovac sloupcu (napr. -odd:, nebo -odd:tab)");
            w.WriteLine();
            w.WriteLine("Priklad:");
            w.WriteLine("  DOPLNDOC.exe sablona.docx data.csv vystup.docx -otevrit");
            w.WriteLine("  DOPLNDOC.exe sablona.docx data.csv vystup\\ -kod:cp852 -otevrit");
        }
    }
}
