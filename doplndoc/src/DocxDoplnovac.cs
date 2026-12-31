using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Text;
using System.Text.RegularExpressions;
using System.Xml;
using System.Xml.Linq;

namespace DoplnDoc
{
    public static class DocxDoplnovac
    {
        private static readonly XNamespace W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
        private static readonly XNamespace XmlNs = XNamespace.Xml;
        private static readonly Regex ZnackaRegex = new Regex(@"\[([^\[\]\r\n]+)\]", RegexOptions.Compiled);

        public static int DoplnDokument(string sablonaCesta, string vystupCesta, IDictionary<string, string> hodnoty)
        {
            string plnaSablona = Path.GetFullPath(sablonaCesta);
            string plnyVystup = Path.GetFullPath(vystupCesta);
            if (string.Equals(plnaSablona, plnyVystup, StringComparison.OrdinalIgnoreCase))
                throw new ArgumentException("Vystupni soubor nesmi byt shodny se sablonou: " + vystupCesta);

            string adresar = Path.GetDirectoryName(plnyVystup);
            if (!string.IsNullOrEmpty(adresar) && !Directory.Exists(adresar))
                Directory.CreateDirectory(adresar);

            string docasny = plnyVystup + ".tmp." + Guid.NewGuid().ToString("N");
            int pocetNahrazeni = 0;
            try
            {
                File.Copy(sablonaCesta, docasny, true);

                using (var archiv = ZipFile.Open(docasny, ZipArchiveMode.Update))
                {
                    var polozky = new List<ZipArchiveEntry>();
                    foreach (var entry in archiv.Entries)
                    {
                        if (JeZpracovatelneXml(entry.FullName))
                            polozky.Add(entry);
                    }

                    foreach (var entry in polozky)
                    {
                        XDocument doc;
                        using (var stream = entry.Open())
                        {
                            doc = XDocument.Load(stream, LoadOptions.PreserveWhitespace);
                        }

                        int nahrazeno = DoplnXml(doc, hodnoty);
                        if (nahrazeno > 0)
                        {
                            pocetNahrazeni += nahrazeno;
                            string fullName = entry.FullName;
                            entry.Delete();
                            var novaPolozka = archiv.CreateEntry(fullName, CompressionLevel.Optimal);
                            using (var outStream = novaPolozka.Open())
                            using (var writer = XmlWriter.Create(outStream, new XmlWriterSettings
                            {
                                Encoding = new UTF8Encoding(false),
                                Indent = false,
                                OmitXmlDeclaration = false
                            }))
                            {
                                doc.Save(writer);
                            }
                        }
                    }
                }

                File.Copy(docasny, plnyVystup, true);
            }
            finally
            {
                if (File.Exists(docasny))
                {
                    try { File.Delete(docasny); } catch { }
                }
            }

            return pocetNahrazeni;
        }

        private static bool JeZpracovatelneXml(string fullName)
        {
            if (string.Equals(fullName, "word/document.xml", StringComparison.OrdinalIgnoreCase))
                return true;
            if (fullName.StartsWith("word/header", StringComparison.OrdinalIgnoreCase) &&
                fullName.EndsWith(".xml", StringComparison.OrdinalIgnoreCase))
                return true;
            if (fullName.StartsWith("word/footer", StringComparison.OrdinalIgnoreCase) &&
                fullName.EndsWith(".xml", StringComparison.OrdinalIgnoreCase))
                return true;
            return false;
        }

        public static int DoplnXml(XDocument doc, IDictionary<string, string> hodnoty)
        {
            var mapa = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
            foreach (var kv in hodnoty)
            {
                string klic = (kv.Key ?? "").Trim();
                if (klic.Length >= 2 && klic[0] == '[' && klic[klic.Length - 1] == ']')
                    klic = klic.Substring(1, klic.Length - 2).Trim();
                if (!string.IsNullOrEmpty(klic))
                    mapa[klic] = kv.Value ?? "";
            }

            int celkem = 0;
            foreach (var odstavec in doc.Descendants(W + "p"))
            {
                celkem += DoplnOdstavec(odstavec, mapa);
            }
            return celkem;
        }

        private sealed class TextovyUsek
        {
            public XElement Element;
            public int Zacatek;
            public int Konec;
        }

        private static int DoplnOdstavec(XElement odstavec, Dictionary<string, string> mapa)
        {
            var useky = new List<TextovyUsek>();
            var sb = new StringBuilder();

            foreach (var t in odstavec.Descendants(W + "t"))
            {
                string val = t.Value ?? "";
                int start = sb.Length;
                sb.Append(val);
                useky.Add(new TextovyUsek
                {
                    Element = t,
                    Zacatek = start,
                    Konec = sb.Length
                });
            }

            if (useky.Count == 0)
                return 0;

            string celyText = sb.ToString();
            if (celyText.IndexOf('[') < 0)
                return 0;

            var shody = ZnackaRegex.Matches(celyText);
            if (shody.Count == 0)
                return 0;

            var kNahrazeni = new List<Tuple<int, int, string>>();
            foreach (Match m in shody)
            {
                string nazev = m.Groups[1].Value.Trim();
                string hodnota;
                if (mapa.TryGetValue(nazev, out hodnota))
                {
                    kNahrazeni.Add(Tuple.Create(m.Index, m.Index + m.Length, hodnota));
                }
            }

            if (kNahrazeni.Count == 0)
                return 0;

            // Nahrazovat od konce, aby se neposouvaly pozice predchozich shod
            for (int i = kNahrazeni.Count - 1; i >= 0; i--)
            {
                int start = kNahrazeni[i].Item1;
                int konec = kNahrazeni[i].Item2;
                string novaHodnota = kNahrazeni[i].Item3;

                NahradUsek(useky, start, konec, novaHodnota);
            }

            return kNahrazeni.Count;
        }

        private static void NahradUsek(List<TextovyUsek> useky, int start, int konec, string novaHodnota)
        {
            int prvniIdx = -1;
            int posledniIdx = -1;

            for (int i = 0; i < useky.Count; i++)
            {
                if (useky[i].Konec > start && useky[i].Zacatek < konec)
                {
                    if (prvniIdx == -1) prvniIdx = i;
                    posledniIdx = i;
                }
            }

            if (prvniIdx == -1)
                return;

            if (prvniIdx == posledniIdx)
            {
                var u = useky[prvniIdx];
                string puvodni = u.Element.Value ?? "";
                int lokStart = start - u.Zacatek;
                int lokDelka = konec - start;
                string novy = puvodni.Substring(0, lokStart) + novaHodnota + puvodni.Substring(lokStart + lokDelka);
                NastavText(u.Element, novy);
            }
            else
            {
                // Prvni usek: ponechat prefix pred start + vlozit novou hodnotu
                var prvni = useky[prvniIdx];
                string prvniText = prvni.Element.Value ?? "";
                int lokStart = start - prvni.Zacatek;
                NastavText(prvni.Element, prvniText.Substring(0, lokStart) + novaHodnota);

                // Prostredni useky: vycistit
                for (int i = prvniIdx + 1; i < posledniIdx; i++)
                {
                    NastavText(useky[i].Element, "");
                }

                // Posledni usek: ponechat suffix za konec
                var posledni = useky[posledniIdx];
                string posledniText = posledni.Element.Value ?? "";
                int lokKonec = konec - posledni.Zacatek;
                NastavText(posledni.Element, posledniText.Substring(lokKonec));
            }
        }

        private static void NastavText(XElement tElement, string text)
        {
            tElement.Value = text;
            if (text.Length > 0 && (char.IsWhiteSpace(text[0]) || char.IsWhiteSpace(text[text.Length - 1])))
            {
                tElement.SetAttributeValue(XmlNs + "space", "preserve");
            }
        }
    }
}
