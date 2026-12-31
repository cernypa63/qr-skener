using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Text;
using System.Xml.Linq;
using Xunit;

namespace DoplnDoc.Tests
{
    public class DoplnDocTests : IDisposable
    {
        private static readonly XNamespace W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
        private readonly string _tempDir;

        static DoplnDocTests()
        {
            Encoding.RegisterProvider(CodePagesEncodingProvider.Instance);
        }

        public DoplnDocTests()
        {
            _tempDir = Path.Combine(Path.GetTempPath(), "doplndoc_test_" + Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(_tempDir);
        }

        public void Dispose()
        {
            if (Directory.Exists(_tempDir))
                Directory.Delete(_tempDir, true);
        }

        private string VytvorDocx(string nazev, string bodyXml, string headerXml = null)
        {
            string cesta = Path.Combine(_tempDir, nazev);
            using (var archiv = ZipFile.Open(cesta, ZipArchiveMode.Create))
            {
                ZapisPolozku(archiv, "word/document.xml",
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                    "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
                    "<w:body>" + bodyXml + "</w:body></w:document>");

                if (headerXml != null)
                {
                    ZapisPolozku(archiv, "word/header1.xml",
                        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                        "<w:hdr xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
                        headerXml + "</w:hdr>");
                }
            }
            return cesta;
        }

        private static void ZapisPolozku(ZipArchive archiv, string jmeno, string obsah)
        {
            var e = archiv.CreateEntry(jmeno);
            using (var sw = new StreamWriter(e.Open(), new UTF8Encoding(false)))
            {
                sw.Write(obsah);
            }
        }

        private static string PrectiTextDocx(string cesta, string cast = "word/document.xml")
        {
            using (var archiv = ZipFile.OpenRead(cesta))
            {
                var e = archiv.GetEntry(cast);
                using (var s = e.Open())
                {
                    var doc = XDocument.Load(s);
                    var sb = new StringBuilder();
                    foreach (var p in doc.Descendants(W + "p"))
                    {
                        foreach (var t in p.Descendants(W + "t"))
                            sb.Append(t.Value);
                        sb.AppendLine();
                    }
                    return sb.ToString();
                }
            }
        }

        [Fact]
        public void NahradZnackyRozsekaneMeziViceRuns()
        {
            string sablona = VytvorDocx("sablona.docx",
                "<w:p><w:r><w:t>Jmeno: [</w:t></w:r><w:r><w:t>zam_</w:t></w:r><w:r><w:t>jmeno] narozen [zam_narozeni]</w:t></w:r></w:p>");
            string vystup = Path.Combine(_tempDir, "vystup.docx");

            var hodnoty = new Dictionary<string, string>
            {
                ["zam_jmeno"] = "Jan Novák",
                ["zam_narozeni"] = "15. 3. 1985"
            };

            int n = DocxDoplnovac.DoplnDokument(sablona, vystup, hodnoty);

            Assert.Equal(2, n);
            string text = PrectiTextDocx(vystup);
            Assert.Contains("Jmeno: Jan Novák narozen 15. 3. 1985", text);
        }

        [Fact]
        public void NahradOpakovaneZnackyAVHlavicce()
        {
            string sablona = VytvorDocx("sablona2.docx",
                "<w:p><w:r><w:t>Zamestnanec: [zam_jmeno]</w:t></w:r></w:p>" +
                "<w:p><w:r><w:t>Podpis: [zam_jmeno], neznam: [ponechat]</w:t></w:r></w:p>",
                "<w:p><w:r><w:t>Dodatek c. [cislo]</w:t></w:r></w:p>");
            string vystup = Path.Combine(_tempDir, "vystup2.docx");

            int n = DocxDoplnovac.DoplnDokument(sablona, vystup, new Dictionary<string, string>
            {
                ["zam_jmeno"] = "Eva Dvořáková",
                ["cislo"] = "2"
            });

            Assert.Equal(3, n);
            string text = PrectiTextDocx(vystup);
            Assert.Contains("Zamestnanec: Eva Dvořáková", text);
            Assert.Contains("Podpis: Eva Dvořáková, neznam: [ponechat]", text);
            Assert.Contains("Dodatek c. 2", PrectiTextDocx(vystup, "word/header1.xml"));
        }

        [Fact]
        public void PrazdnaHodnotaVymazeZnacku()
        {
            string sablona = VytvorDocx("sablona_osvc.docx",
                "<w:p><w:r><w:t>Zastoupeny: </w:t></w:r><w:r><w:t>[firma_zastupce]</w:t></w:r></w:p>");
            string vystup = Path.Combine(_tempDir, "osvc.docx");

            DocxDoplnovac.DoplnDokument(sablona, vystup, new Dictionary<string, string>
            {
                ["firma_zastupce"] = ""
            });

            Assert.Equal("Zastoupeny: ", PrectiTextDocx(vystup).TrimEnd('\r', '\n'));
        }

        [Fact]
        public void AutoDetekceKodovaniCp852Cp1250Utf8AKamenicky()
        {
            string vzorek = "zam_jmeno;misto\r\nPříliš žluťoučký kůň;Říčany u Prahy\r\n";

            byte[] b852 = Encoding.GetEncoding(852).GetBytes(vzorek);
            string k852;
            Assert.Equal(vzorek, CsvCtecka.Dekoduj(b852, "auto", out k852));
            Assert.Equal("cp852", k852);

            byte[] b1250 = Encoding.GetEncoding(1250).GetBytes(vzorek);
            string k1250;
            Assert.Equal(vzorek, CsvCtecka.Dekoduj(b1250, "auto", out k1250));
            Assert.Equal("cp1250", k1250);

            byte[] butf8 = Encoding.UTF8.GetBytes(vzorek);
            string kutf8;
            Assert.Equal(vzorek, CsvCtecka.Dekoduj(butf8, "auto", out kutf8));
            Assert.Equal("utf8", kutf8);

            // Kamenicky: "Český Říčany" -> 0x80='Č', 'e','s','k', 0x98='ý', ' ', 0x9E='Ř', 0xA1='í', 0x87='č', 'a','n','y'
            byte[] bkamen = { 0x80, (byte)'e', (byte)'s', (byte)'k', 0x98, (byte)' ', 0x9E, 0xA1, 0x87, (byte)'a', (byte)'n', (byte)'y' };
            string kkamen;
            Assert.Equal("Český Říčany", CsvCtecka.Dekoduj(bkamen, "kamen", out kkamen));
            Assert.Equal("kamen", kkamen);
        }

        [Fact]
        public void BezHlavickyMapujeNaCisla1AzN()
        {
            var data = CsvCtecka.ParsujText("Jan Novák;15. 3. 1985;Praha 1\n", bezHlavicky: true, zadanyOddelovac: null);
            Assert.Single(data.Radky);
            Assert.Equal("Jan Novák", data.Radky[0]["1"]);
            Assert.Equal("15. 3. 1985", data.Radky[0]["2"]);
            Assert.Equal("Praha 1", data.Radky[0]["3"]);
        }

        [Fact]
        public void AplikaceGenerujeViceSouboruAOtevreJe()
        {
            string sablona = VytvorDocx("dpp.docx",
                "<w:p><w:r><w:t>[zam_jmeno] - [firma_nazev]</w:t></w:r></w:p>");
            string csv = Path.Combine(_tempDir, "data.csv");
            File.WriteAllText(csv,
                "soubor;[zam_jmeno];firma_nazev\r\n" +
                "Novak_Jan;Jan Novák;ABC s.r.o.\r\n" +
                "Dvorakova_Eva;Eva Dvořáková;\"Firma; s.r.o.\"\r\n",
                Encoding.GetEncoding(852));

            string outDir = Path.Combine(_tempDir, "vystup");
            var otevrene = new List<string>();
            var swOut = new StringWriter();
            var swErr = new StringWriter();

            int kod = Aplikace.Spust(new[] { sablona, csv, outDir, "-otevrit" }, swOut, swErr, p => otevrene.Add(p));

            Assert.Equal(0, kod);
            Assert.Equal("", swErr.ToString());
            Assert.Equal(2, otevrene.Count);

            string s1 = Path.Combine(outDir, "Novak_Jan.docx");
            string s2 = Path.Combine(outDir, "Dvorakova_Eva.docx");
            Assert.True(File.Exists(s1));
            Assert.True(File.Exists(s2));
            Assert.Contains("Jan Novák - ABC s.r.o.", PrectiTextDocx(s1));
            Assert.Contains("Eva Dvořáková - Firma; s.r.o.", PrectiTextDocx(s2));
        }

        [Fact]
        public void AplikaceJedenRadekPrimeJmenoSouboru()
        {
            string sablona = VytvorDocx("dpp1.docx",
                "<w:p><w:r><w:t>Dodatek: [zam_jmeno]</w:t></w:r></w:p>");
            string csv = Path.Combine(_tempDir, "jeden.csv");
            File.WriteAllText(csv, "zam_jmeno\r\nKarel Svoboda\r\n", Encoding.UTF8);
            string cil = Path.Combine(_tempDir, "hotovo.docx");

            int kod = Aplikace.Spust(new[] { sablona, csv, cil }, new StringWriter(), new StringWriter());

            Assert.Equal(0, kod);
            Assert.True(File.Exists(cil));
            Assert.Contains("Dodatek: Karel Svoboda", PrectiTextDocx(cil));
        }

        [Fact]
        public void RealnaSablonaDppNahradiVsechnyZnacky()
        {
            string korenova = Path.GetFullPath(Path.Combine(AppContext.BaseDirectory, "..", "..", "..", ".."));
            string sablona = Path.Combine(korenova, "vzory", "Vzor_dodatku_k_DPP_sablona.docx");
            string csv = Path.Combine(korenova, "vzory", "data_vzor.csv");
            string outDir = Path.Combine(_tempDir, "dpp_out");

            var swOut = new StringWriter();
            var swErr = new StringWriter();
            int kod = Aplikace.Spust(new[] { sablona, csv, outDir }, swOut, swErr);

            Assert.Equal(0, kod);
            Assert.Equal("", swErr.ToString());

            string cil = Path.Combine(outDir, "Dodatek_DPP_Novak_Jan.docx");
            Assert.True(File.Exists(cil));

            string text = PrectiTextDocx(cil);
            Assert.DoesNotContain("[", text);
            Assert.DoesNotContain("]", text);
            Assert.Contains("DODATEK Č. 1", text);
            Assert.Contains("Ukázková firma s.r.o.", text);
            Assert.Contains("Jan Novák", text);
            Assert.Contains("Ing. Petr Král, jednatel", text);
            Assert.Contains("do 31. 12. 2027.", text);
            Assert.Contains("V Praze dne 15. 12. 2026", text);
        }

        [Fact]
        public void SloupecSouborNeunikneZVystupniSlozky()
        {
            string outDir = Path.Combine(_tempDir, "bezpecna_slozka");
            var nast = new Nastaveni
            {
                SablonaCesta = Path.Combine(_tempDir, "sablona.docx"),
                CsvCesta = Path.Combine(_tempDir, "data.csv"),
                VystupCesta = outDir
            };

            string c1 = Aplikace.UrciVystupniCestu(nast, new Dictionary<string, string> { ["soubor"] = @"C:\Windows\hack.docx" }, 1, 1);
            string c2 = Aplikace.UrciVystupniCestu(nast, new Dictionary<string, string> { ["soubor"] = "../../mimo.docx" }, 1, 1);
            string c3 = Aplikace.UrciVystupniCestu(nast, new Dictionary<string, string> { ["soubor"] = ".." }, 1, 1);

            Assert.Equal(Path.GetFullPath(outDir), Path.GetDirectoryName(Path.GetFullPath(c1)));
            Assert.Equal(Path.GetFullPath(outDir), Path.GetDirectoryName(Path.GetFullPath(c2)));
            Assert.Equal(Path.GetFullPath(outDir), Path.GetDirectoryName(Path.GetFullPath(c3)));
        }

        [Fact]
        public void DuplicitniNazvySouboruVDavceSeNeprepisou()
        {
            string sablona = VytvorDocx("dup.docx", "<w:p><w:r><w:t>[zam_jmeno]</w:t></w:r></w:p>");
            string csv = Path.Combine(_tempDir, "dup.csv");
            File.WriteAllText(csv,
                "soubor;zam_jmeno\r\n" +
                "Novak.docx;Jan Novák 1\r\n" +
                "Novak.docx;Jan Novák 2\r\n",
                Encoding.UTF8);

            string outDir = Path.Combine(_tempDir, "dup_out");
            int kod = Aplikace.Spust(new[] { sablona, csv, outDir }, new StringWriter(), new StringWriter());

            Assert.Equal(0, kod);
            Assert.Contains("Jan Novák 1", PrectiTextDocx(Path.Combine(outDir, "Novak.docx")));
            Assert.Contains("Jan Novák 2", PrectiTextDocx(Path.Combine(outDir, "Novak_2.docx")));
        }

        [Fact]
        public void DetekceOddelovaceIgnorujeStrednikVUvozovkach()
        {
            var data = CsvCtecka.ParsujText("\"Firma; s.r.o.\",Jan Novák\n", bezHlavicky: true, zadanyOddelovac: null);
            Assert.Single(data.Radky);
            Assert.Equal("Firma; s.r.o.", data.Radky[0]["1"]);
            Assert.Equal("Jan Novák", data.Radky[0]["2"]);
        }

        [Fact]
        public void NeplatnaSablonaNeprepiseExistujiciVystup()
        {
            string rozbitaSablona = Path.Combine(_tempDir, "rozbita.docx");
            File.WriteAllText(rozbitaSablona, "toto neni zip");
            string existujici = Path.Combine(_tempDir, "existujici.docx");
            File.WriteAllText(existujici, "puvodni obsah");

            Assert.ThrowsAny<Exception>(() =>
                DocxDoplnovac.DoplnDokument(rozbitaSablona, existujici, new Dictionary<string, string>()));

            Assert.Equal("puvodni obsah", File.ReadAllText(existujici));
        }

        [Fact]
        public void NeuzavreneUvozovkyVCsvVyhodiChybu()
        {
            Assert.Throws<ArgumentException>(() =>
                CsvCtecka.ParsujText("zam_jmeno;misto\r\n\"Jan Novák;Praha\r\nEva Dvořáková;Brno\r\n", false, null));
        }

        [Fact]
        public void VystupShodnySeSablonouVyhodiChybu()
        {
            string sablona = VytvorDocx("orig.docx", "<w:p><w:r><w:t>[zam_jmeno]</w:t></w:r></w:p>");
            Assert.Throws<ArgumentException>(() =>
                DocxDoplnovac.DoplnDokument(sablona, sablona, new Dictionary<string, string> { ["zam_jmeno"] = "Jan" }));
            Assert.Contains("[zam_jmeno]", PrectiTextDocx(sablona));
        }
    }
}
