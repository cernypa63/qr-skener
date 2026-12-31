using System;
using System.Collections.Generic;
using System.IO;
using System.Text;

namespace DoplnDoc
{
    public sealed class CsvData
    {
        public List<string> Hlavicka { get; } = new List<string>();
        public List<Dictionary<string, string>> Radky { get; } = new List<Dictionary<string, string>>();
        public string PouziteKodovani { get; set; } = "";
    }

    public static class CsvCtecka
    {
        // Mapovani znakove sady Kamenickych (KEYBCS2 / CP895) pro bajty 0x80..0xAF
        private static readonly char[] KamenickyTabulka =
        {
            '\u010C', '\u00FC', '\u00E9', '\u010F', '\u00E4', '\u010E', '\u0164', '\u010D', // 80-87: Č ü é ď ä Ď Ť č
            '\u011B', '\u011A', '\u0139', '\u00CD', '\u013E', '\u013A', '\u00C4', '\u00C1', // 88-8F: ě Ě Ĺ Í ľ ĺ Ä Á
            '\u00C9', '\u017E', '\u017D', '\u00F4', '\u00F6', '\u00D3', '\u016F', '\u00DA', // 90-97: É ž Ž ô ö Ó ů Ú
            '\u00FD', '\u00D6', '\u00DC', '\u0160', '\u013D', '\u00DD', '\u0158', '\u0165', // 98-9F: ý Ö Ü Š Ľ Ý Ř ť
            '\u00E1', '\u00ED', '\u00F3', '\u00FA', '\u0148', '\u0147', '\u016E', '\u00D4', // A0-A7: á í ó ú ň Ň Ů Ô
            '\u0161', '\u0159', '\u0155', '\u0154', '\u00BC', '\u00A7', '\u00AB', '\u00BB', // A8-AF: š ř ŕ Ŕ ¼ § « »
        };

        private static readonly HashSet<char> CeskeZnaky = new HashSet<char>(
            "áčďéěíňóřšťúůýžÁČĎÉĚÍŇÓŘŠŤÚŮÝŽ");

        public static CsvData NactiSoubor(string cesta, string kodovani, bool bezHlavicky, char? oddelovac)
        {
            byte[] bajty = File.ReadAllBytes(cesta);
            string pouzite;
            string text = Dekoduj(bajty, kodovani, out pouzite);
            CsvData data = ParsujText(text, bezHlavicky, oddelovac);
            data.PouziteKodovani = pouzite;
            return data;
        }

        public static string Dekoduj(byte[] bajty, string kodovani, out string pouziteKodovani)
        {
            string k = (kodovani ?? "auto").Trim().ToLowerInvariant();

            if (k == "utf8" || k == "utf-8")
            {
                pouziteKodovani = "utf8";
                return OdstranBom(Encoding.UTF8.GetString(bajty));
            }

            if (k == "cp852" || k == "852" || k == "dos" || k == "latin2")
            {
                pouziteKodovani = "cp852";
                return Encoding.GetEncoding(852).GetString(bajty);
            }

            if (k == "cp1250" || k == "1250" || k == "win1250" || k == "windows-1250")
            {
                pouziteKodovani = "cp1250";
                return Encoding.GetEncoding(1250).GetString(bajty);
            }

            if (k == "kamen" || k == "kamenicky" || k == "895" || k == "keybcs2")
            {
                pouziteKodovani = "kamen";
                return DekodujKamenicky(bajty);
            }

            if (k != "auto")
            {
                throw new ArgumentException("Nezname kodovani: " + kodovani + " (povoleno: auto, cp852, cp1250, utf8, kamen)");
            }

            // 1. UTF-8 BOM
            if (bajty.Length >= 3 && bajty[0] == 0xEF && bajty[1] == 0xBB && bajty[2] == 0xBF)
            {
                pouziteKodovani = "utf8";
                return Encoding.UTF8.GetString(bajty, 3, bajty.Length - 3);
            }

            // 2. Ciste ASCII
            bool maNeAscii = false;
            for (int i = 0; i < bajty.Length; i++)
            {
                if (bajty[i] >= 0x80)
                {
                    maNeAscii = true;
                    break;
                }
            }
            if (!maNeAscii)
            {
                pouziteKodovani = "utf8";
                return Encoding.ASCII.GetString(bajty);
            }

            // 3. Zkusit striktni UTF-8 (pokud ma platne vicebajtove sekvence, je to temer jiste UTF-8)
            try
            {
                var utf8Strict = new UTF8Encoding(false, true);
                string utf8Text = utf8Strict.GetString(bajty);
                pouziteKodovani = "utf8";
                return OdstranBom(utf8Text);
            }
            catch (DecoderFallbackException)
            {
                // Neni platne UTF-8 -> vyber mezi CP852 a CP1250 podle ceskych znaku
            }

            string text852 = Encoding.GetEncoding(852).GetString(bajty);
            string text1250 = Encoding.GetEncoding(1250).GetString(bajty);

            int skore852 = SpocitejCeskeSkore(text852);
            int skore1250 = SpocitejCeskeSkore(text1250);

            if (skore852 > skore1250)
            {
                pouziteKodovani = "cp852";
                return text852;
            }

            pouziteKodovani = "cp1250";
            return text1250;
        }

        private static string DekodujKamenicky(byte[] bajty)
        {
            var sb = new StringBuilder(bajty.Length);
            Encoding cp852 = Encoding.GetEncoding(852);
            for (int i = 0; i < bajty.Length; i++)
            {
                byte b = bajty[i];
                if (b < 0x80)
                {
                    sb.Append((char)b);
                }
                else if (b <= 0xAF)
                {
                    sb.Append(KamenickyTabulka[b - 0x80]);
                }
                else
                {
                    sb.Append(cp852.GetString(bajty, i, 1));
                }
            }
            return sb.ToString();
        }

        private static int SpocitejCeskeSkore(string text)
        {
            int skore = 0;
            for (int i = 0; i < text.Length; i++)
            {
                char c = text[i];
                if (CeskeZnaky.Contains(c))
                {
                    skore += 3;
                }
                else if (c > 0x7F && !char.IsWhiteSpace(c) && c != '\u00A7' && c != '\u201E' && c != '\u201C' && c != '\u2013')
                {
                    // Nezname / graficke / divne znaky snizuji skore
                    skore -= 2;
                }
            }
            return skore;
        }

        private static string OdstranBom(string text)
        {
            if (text.Length > 0 && text[0] == '\uFEFF')
                return text.Substring(1);
            return text;
        }

        public static CsvData ParsujText(string text, bool bezHlavicky, char? zadanyOddelovac)
        {
            var vysledek = new CsvData();
            if (string.IsNullOrWhiteSpace(text))
                return vysledek;

            char odd = zadanyOddelovac ?? ZjistiOddelovac(text);
            List<List<string>> radky = ParsujRadky(text, odd);

            // Odfiltrovat uplne prazdne radky
            var neprazdne = new List<List<string>>();
            foreach (var r in radky)
            {
                bool maObsah = false;
                foreach (var bunka in r)
                {
                    if (!string.IsNullOrWhiteSpace(bunka))
                    {
                        maObsah = true;
                        break;
                    }
                }
                if (maObsah)
                    neprazdne.Add(r);
            }

            if (neprazdne.Count == 0)
                return vysledek;

            int startIndex;
            if (bezHlavicky)
            {
                int maxSloupcu = 0;
                foreach (var r in neprazdne)
                {
                    if (r.Count > maxSloupcu) maxSloupcu = r.Count;
                }
                for (int i = 1; i <= maxSloupcu; i++)
                    vysledek.Hlavicka.Add(i.ToString());
                startIndex = 0;
            }
            else
            {
                foreach (var sloupec in neprazdne[0])
                    vysledek.Hlavicka.Add(NormalizujNazevPole(sloupec));
                startIndex = 1;
            }

            for (int i = startIndex; i < neprazdne.Count; i++)
            {
                var radek = neprazdne[i];
                var slovnik = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
                for (int c = 0; c < vysledek.Hlavicka.Count; c++)
                {
                    string klic = vysledek.Hlavicka[c];
                    if (string.IsNullOrEmpty(klic)) continue;
                    string hodnota = c < radek.Count ? radek[c].Trim() : "";
                    slovnik[klic] = hodnota;
                }
                vysledek.Radky.Add(slovnik);
            }

            return vysledek;
        }

        private static string NormalizujNazevPole(string nazev)
        {
            string s = (nazev ?? "").Trim();
            if (s.Length >= 2 && s[0] == '[' && s[s.Length - 1] == ']')
                s = s.Substring(1, s.Length - 2).Trim();
            return s;
        }

        private static char ZjistiOddelovac(string text)
        {
            bool maStrednik = false;
            bool maTab = false;
            bool maCarka = false;
            bool vUvozovkach = false;
            bool zacatekPole = true;

            for (int i = 0; i < text.Length; i++)
            {
                char c = text[i];
                if (vUvozovkach)
                {
                    if (c == '"')
                    {
                        if (i + 1 < text.Length && text[i + 1] == '"')
                            i++;
                        else
                            vUvozovkach = false;
                    }
                    continue;
                }

                if (c == '"' && zacatekPole)
                {
                    vUvozovkach = true;
                    zacatekPole = false;
                }
                else if (c == '\r' || c == '\n')
                {
                    break;
                }
                else if (c == ';') { maStrednik = true; zacatekPole = true; }
                else if (c == '\t') { maTab = true; zacatekPole = true; }
                else if (c == ',') { maCarka = true; zacatekPole = true; }
                else { zacatekPole = false; }
            }

            if (maStrednik) return ';';
            if (maTab) return '\t';
            if (maCarka) return ',';
            return ';';
        }

        private static List<List<string>> ParsujRadky(string text, char odd)
        {
            var radky = new List<List<string>>();
            var aktualniRadek = new List<string>();
            var bunka = new StringBuilder();
            bool vUvozovkach = false;

            for (int i = 0; i < text.Length; i++)
            {
                char c = text[i];
                if (vUvozovkach)
                {
                    if (c == '"')
                    {
                        if (i + 1 < text.Length && text[i + 1] == '"')
                        {
                            bunka.Append('"');
                            i++;
                        }
                        else
                        {
                            vUvozovkach = false;
                        }
                    }
                    else
                    {
                        bunka.Append(c);
                    }
                }
                else
                {
                    if (c == '"' && bunka.Length == 0)
                    {
                        vUvozovkach = true;
                    }
                    else if (c == odd)
                    {
                        aktualniRadek.Add(bunka.ToString());
                        bunka.Clear();
                    }
                    else if (c == '\r')
                    {
                        if (i + 1 < text.Length && text[i + 1] == '\n')
                            i++;
                        aktualniRadek.Add(bunka.ToString());
                        bunka.Clear();
                        radky.Add(aktualniRadek);
                        aktualniRadek = new List<string>();
                    }
                    else if (c == '\n')
                    {
                        aktualniRadek.Add(bunka.ToString());
                        bunka.Clear();
                        radky.Add(aktualniRadek);
                        aktualniRadek = new List<string>();
                    }
                    else
                    {
                        bunka.Append(c);
                    }
                }
            }

            if (vUvozovkach)
            {
                throw new ArgumentException("Neuzavrene uvozovky v CSV souboru.");
            }

            if (bunka.Length > 0 || aktualniRadek.Count > 0)
            {
                aktualniRadek.Add(bunka.ToString());
                radky.Add(aktualniRadek);
            }

            return radky;
        }
    }
}
