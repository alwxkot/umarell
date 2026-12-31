package org.locallecture.recorder;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;
import java.util.zip.GZIPInputStream;

/**
 * Manages built-in (en-ru-uk) and downloadable / imported TinyASR (.tzf / .tzf.gz) language packs.
 * Reads embedded language codes directly from TZF binary headers in <1 ms without loading weights.
 */
final class LangPacks {
    static final String BUILTIN_ID = "en-ru-uk";
    private static final String HF_BASE = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/";

    static final class Pack {
        final String id;
        final String nameRu, nameEn;
        final long gzBytes;
        final boolean builtIn;
        Pack(String id, String nameRu, String nameEn, long gzBytes, boolean builtIn) {
            this.id = id; this.nameRu = nameRu; this.nameEn = nameEn;
            this.gzBytes = gzBytes; this.builtIn = builtIn;
        }
        String label(boolean en) { return en ? nameEn : nameRu; }
        String url() { return HF_BASE + id + ".tzf.gz"; }
    }

    static final class LangOption {
        final String code;
        final String packId;
        LangOption(String code, String packId) { this.code = code; this.packId = packId; }
        String label(boolean en) { return languageName(code, en); }
    }

    /** Official TelegramMessenger/TinyASR model catalog (verified filenames & compressed sizes). */
    static final List<Pack> CATALOG = Collections.unmodifiableList(Arrays.asList(
            new Pack(BUILTIN_ID, "Русский, Английский, Украинский", "Russian, English, Ukrainian", 33400935L, true),
            new Pack("fr-de", "Французский, Немецкий", "French, German", 32274593L, false),
            new Pack("en-es-it-pt", "Испанский, Итальянский, Португальский", "Spanish, Italian, Portuguese", 32201841L, false),
            new Pack("pl-cs-sk", "Польский, Чешский, Словацкий", "Polish, Czech, Slovak", 31813763L, false),
            new Pack("zh", "Китайский (упрощённый и традиционный)", "Chinese (Simplified & Traditional)", 37248428L, false),
            new Pack("ja", "Японский", "Japanese", 38764152L, false),
            new Pack("ko", "Корейский", "Korean", 37771646L, false),
            new Pack("tr-az", "Турецкий, Азербайджанский", "Turkish, Azerbaijani", 31313496L, false),
            new Pack("ar", "Арабский", "Arabic", 31288180L, false),
            new Pack("kk-ky", "Казахский, Киргизский", "Kazakh, Kyrgyz", 37766858L, false),
            new Pack("be", "Белорусский", "Belarusian", 36771925L, false),
            new Pack("uz", "Узбекский", "Uzbek", 34192838L, false),
            new Pack("ka-hy", "Грузинский, Армянский", "Georgian, Armenian", 36813389L, false),
            new Pack("nl-sv-no-da-is-af", "Нидерландский, Шведский, Норвежский, Датский, Исландский, Африкаанс", "Dutch, Swedish, Norwegian, Danish, Icelandic, Afrikaans", 38278216L, false),
            new Pack("bg-sr-hr-bs-sl-mk", "Болгарский, Сербский, Хорватский, Боснийский, Словенский, Македонский", "Bulgarian, Serbian, Croatian, Bosnian, Slovenian, Macedonian", 36792910L, false),
            new Pack("hu-fi-et", "Венгерский, Финский, Эстонский", "Hungarian, Finnish, Estonian", 37774766L, false),
            new Pack("lt-lv", "Литовский, Латышский", "Lithuanian, Latvian", 36807639L, false),
            new Pack("ro-sq", "Румынский, Албанский", "Romanian, Albanian", 36809390L, false),
            new Pack("el", "Греческий", "Greek", 35845004L, false),
            new Pack("he", "Иврит", "Hebrew", 37799563L, false),
            new Pack("fa", "Персидский", "Persian", 35815690L, false),
            new Pack("hi-mr-ur", "Хинди, Маратхи, Урду", "Hindi, Marathi, Urdu", 31845582L, false),
            new Pack("id-ms", "Индонезийский, Малайский", "Indonesian, Malay", 31307736L, false),
            new Pack("vi", "Вьетнамский", "Vietnamese", 36794068L, false),
            new Pack("th-lo", "Тайский, Лаосский", "Thai, Lao", 36804870L, false),
            new Pack("yue", "Кантонский", "Cantonese", 39728127L, false),
            new Pack("tt-ba", "Татарский, Башкирский", "Tatar, Bashkir", 37754681L, false),
            new Pack("tg", "Таджикский", "Tajik", 36742394L, false),
            new Pack("tk", "Туркменский", "Turkmen", 36778359L, false),
            new Pack("mn", "Монгольский", "Mongolian", 36715471L, false),
            new Pack("bn", "Бенгальский", "Bengali", 35834382L, false),
            new Pack("ta-te-kn-ml", "Тамильский, Телугу, Каннада, Малаялам", "Tamil, Telugu, Kannada, Malayalam", 38749394L, false),
            new Pack("gu-bn-pa-si-or-as", "Гуджарати, Панджаби, Сингальский, Одия, Ассамский", "Gujarati, Punjabi, Sinhala, Odia, Assamese", 38290793L, false),
            new Pack("ku", "Курдский", "Kurdish", 36787158L, false),
            new Pack("my", "Бирманский", "Burmese", 35838550L, false),
            new Pack("en-km", "Кхмерский", "Khmer", 30127841L, false),
            new Pack("am", "Амхарский", "Amharic", 36730123L, false)
    ));

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "langpacks");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    static File packFile(Context c, String packId) {
        return new File(dir(c), packId + ".tzf");
    }

    static boolean isInstalled(Context c, String packId) {
        if (BUILTIN_ID.equals(packId)) return true;
        File f = packFile(c, packId);
        return f.isFile() && f.length() > 1024;
    }

    static List<File> extraPackFiles(Context c) {
        File[] files = dir(c).listFiles((d, n) -> n.endsWith(".tzf"));
        if (files == null || files.length == 0) return Collections.emptyList();
        Arrays.sort(files, Comparator.comparing(File::getName));
        ArrayList<File> out = new ArrayList<>();
        for (File f : files) if (f.isFile() && f.length() > 1024) out.add(f);
        return out;
    }

    static boolean deletePack(Context c, String packId) {
        if (BUILTIN_ID.equals(packId)) return false;
        File f = packFile(c, packId);
        return !f.exists() || f.delete();
    }

    /** Returns all speech languages currently available (built-in ru/en/uk + any installed packs). */
    static List<LangOption> installedLanguages(Context c) {
        ArrayList<LangOption> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        addOption(out, seen, "ru", BUILTIN_ID);
        addOption(out, seen, "en", BUILTIN_ID);
        addOption(out, seen, "uk", BUILTIN_ID);
        for (File f : extraPackFiles(c)) {
            String pid = f.getName().substring(0, f.getName().length() - 4);
            try {
                for (String code : readTzfLanguages(f)) {
                    addOption(out, seen, code, pid);
                }
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static void addOption(List<LangOption> out, Set<String> seen, String code, String packId) {
        if (code == null || code.trim().isEmpty()) return;
        String key = code.trim().toLowerCase(Locale.ROOT);
        if (seen.add(key)) out.add(new LangOption(code.trim(), packId));
    }

    static boolean isLanguageAvailable(Context c, String code) {
        if (code == null || code.trim().isEmpty()) return false;
        String want = code.trim().toLowerCase(Locale.ROOT);
        for (LangOption opt : installedLanguages(c)) {
            if (opt.code.toLowerCase(Locale.ROOT).equals(want)) return true;
        }
        return false;
    }

    /** Resolves the .tzf model File on disk that supports the requested language code. */
    static File modelForLanguage(Context c, String langCode) throws Exception {
        String want = langCode == null || langCode.trim().isEmpty() ? "ru" : langCode.trim().toLowerCase(Locale.ROOT);
        if ("ru".equals(want) || "en".equals(want) || "uk".equals(want)) {
            return Store.asset(c, "en-ru-uk.tzf");
        }
        for (File f : extraPackFiles(c)) {
            try {
                for (String code : readTzfLanguages(f)) {
                    if (code.toLowerCase(Locale.ROOT).equals(want)) return f;
                }
            } catch (Exception ignored) {}
        }
        throw new IOException(L10n.t(c,
                "Языковой пакет для «" + langCode + "» не установлен. Скачай его в Настройки → Языковые пакеты.",
                "Language pack for \"" + langCode + "\" is not installed. Download it in Settings → Language packs."));
    }

    /** Downloads a .tzf.gz pack from HuggingFace, unpacks and validates its TZF header atomically. */
    static List<String> download(Context c, Pack pack, IntConsumer progress, BooleanSupplier cancelled) throws Exception {
        File cacheDir = new File(c.getCacheDir(), "langpack_dl");
        if (!cacheDir.isDirectory()) cacheDir.mkdirs();
        File gzTmp = new File(cacheDir, pack.id + ".tzf.gz.part");
        File tzfTmp = new File(cacheDir, pack.id + ".tzf.part");
        gzTmp.delete();
        tzfTmp.delete();
        HttpURLConnection conn = null;
        try {
            conn = openWithRedirects(pack.url(), 6);
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new IOException(L10n.t(c,
                        "Сервер вернул ошибку " + code,
                        "Server returned HTTP " + code));
            }
            long total = conn.getContentLengthLong();
            if (total <= 0) total = pack.gzBytes;
            long received = 0;
            int lastPct = -1;
            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 65536);
                 FileOutputStream out = new FileOutputStream(gzTmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelled != null && cancelled.getAsBoolean()) {
                        throw new InterruptedIOException(L10n.t(c, "Загрузка отменена", "Download cancelled"));
                    }
                    out.write(buf, 0, n);
                    received += n;
                    if (progress != null && total > 0) {
                        int pct = (int) Math.min(88, (received * 88) / total);
                        if (pct > lastPct) { lastPct = pct; progress.accept(pct); }
                    }
                }
                out.flush();
            }
            if (cancelled != null && cancelled.getAsBoolean()) {
                throw new InterruptedIOException(L10n.t(c, "Загрузка отменена", "Download cancelled"));
            }
            if (progress != null) progress.accept(90);
            try (InputStream gz = new GZIPInputStream(new BufferedInputStream(new FileInputStream(gzTmp), 65536));
                 FileOutputStream out = new FileOutputStream(tzfTmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = gz.read(buf)) != -1) {
                    if (cancelled != null && cancelled.getAsBoolean()) {
                        throw new InterruptedIOException(L10n.t(c, "Загрузка отменена", "Download cancelled"));
                    }
                    out.write(buf, 0, n);
                }
                out.flush();
                out.getFD().sync();
            }
            if (progress != null) progress.accept(97);
            List<String> langs = readTzfLanguages(tzfTmp);
            if (langs.isEmpty()) {
                throw new IOException(L10n.t(c, "Повреждённый языковой пакет", "Corrupted language pack"));
            }
            File dest = packFile(c, pack.id);
            Store.move(tzfTmp, dest);
            if (progress != null) progress.accept(100);
            return langs;
        } finally {
            if (conn != null) conn.disconnect();
            gzTmp.delete();
            tzfTmp.delete();
        }
    }

    /** Imports a user-picked .tzf or .tzf.gz file into files/langpacks/ after TZF header validation. */
    static List<String> importFile(Context c, Uri uri) throws Exception {
        if (uri == null) throw new IOException(L10n.t(c, "Файл не выбран", "No file selected"));
        File cacheDir = new File(c.getCacheDir(), "langpack_dl");
        if (!cacheDir.isDirectory()) cacheDir.mkdirs();
        File rawTmp = new File(cacheDir, "import_" + UUID.randomUUID() + ".tmp");
        File tzfTmp = new File(cacheDir, "import_" + UUID.randomUUID() + ".tzf");
        try {
            try (InputStream in = c.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(rawTmp)) {
                if (in == null) throw new IOException(L10n.t(c, "Нет доступа к файлу", "Cannot open file"));
                Materials.copy(in, out);
                out.flush();
            }
            if (rawTmp.length() < 64) {
                throw new IOException(L10n.t(c, "Файл не является моделью TinyASR", "File is not a TinyASR model"));
            }
            byte[] head = new byte[4];
            try (FileInputStream fis = new FileInputStream(rawTmp)) {
                if (fis.read(head) < 4) throw new IOException("Truncated");
            }
            boolean isGzip = (head[0] == (byte) 0x1F && head[1] == (byte) 0x8B);
            File candidate;
            if (isGzip) {
                try (InputStream gz = new GZIPInputStream(new BufferedInputStream(new FileInputStream(rawTmp), 65536));
                     FileOutputStream out = new FileOutputStream(tzfTmp)) {
                    Materials.copy(gz, out);
                    out.flush();
                    out.getFD().sync();
                }
                candidate = tzfTmp;
            } else {
                candidate = rawTmp;
            }
            List<String> langs = readTzfLanguages(candidate);
            if (langs.isEmpty()) {
                throw new IOException(L10n.t(c, "Файл не является моделью TinyASR (.tzf)", "File is not a TinyASR (.tzf) model"));
            }
            String rawName = Store.name(c, uri).toLowerCase(Locale.ROOT);
            String id = rawName.replaceAll("\\.tzf(\\.gz)?$", "").replaceAll("[^a-z0-9\\-_]+", "-").replaceAll("^-+|-+$", "");
            if (id.isEmpty() || BUILTIN_ID.equals(id)) id = String.join("-", langs).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\-_]+", "-");
            if (id.isEmpty() || BUILTIN_ID.equals(id)) id = "custom-" + (System.currentTimeMillis() % 10000);
            File dest = packFile(c, id);
            Store.move(candidate, dest);
            return langs;
        } finally {
            rawTmp.delete();
            tzfTmp.delete();
        }
    }

    private static HttpURLConnection openWithRedirects(String urlStr, int maxHops) throws IOException {
        String current = urlStr;
        for (int hop = 0; hop <= maxHops; hop++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", "Umarell-Android");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) throw new IOException("Empty redirect");
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("Too many redirects");
    }

    /**
     * Parses TinyASR TZF1..TZF7 binary header (magic + cfg map + text map) in <1 ms
     * and returns the ordered list of language codes declared inside the model file.
     */
    static List<String> readTzfLanguages(File file) throws IOException {
        try (InputStream raw = new BufferedInputStream(new FileInputStream(file), 8192)) {
            byte[] magicBytes = readExact(raw, 4);
            String magic = new String(magicBytes, StandardCharsets.US_ASCII);
            boolean v3 = "TZF3".equals(magic) || "TZF4".equals(magic) || "TZF5".equals(magic)
                    || "TZF6".equals(magic) || "TZF7".equals(magic);
            boolean v12 = "TZF1".equals(magic) || "TZF2".equals(magic);
            if (!v3 && !v12) {
                throw new IOException("Not a TinyASR TZF model (" + magic + ")");
            }
            int cfgCount = readU32(raw);
            if (cfgCount < 0 || cfgCount > 2000) throw new IOException("Invalid TZF cfg header");
            for (int i = 0; i < cfgCount; i++) {
                skipStr(raw);
                readU32(raw);
            }
            ArrayList<String> langs = new ArrayList<>();
            if (v3) {
                int txtCount = readU32(raw);
                if (txtCount < 0 || txtCount > 4000) throw new IOException("Invalid TZF text header");
                TreeMap<Integer, String> ordered = new TreeMap<>();
                for (int i = 0; i < txtCount; i++) {
                    String k = readStr(raw);
                    String v = readStr(raw);
                    if (k.startsWith("lang.") && k.indexOf('.', 5) < 0) {
                        try {
                            int idx = Integer.parseInt(k.substring(5));
                            if (!v.trim().isEmpty()) ordered.put(idx, v.trim());
                        } catch (NumberFormatException ignored) {}
                    }
                }
                langs.addAll(ordered.values());
            }
            return langs;
        }
    }

    private static byte[] readExact(InputStream in, int len) throws IOException {
        byte[] buf = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n < 0) throw new EOFException("Unexpected EOF in TZF header");
            off += n;
        }
        return buf;
    }

    private static int readU16(InputStream in) throws IOException {
        byte[] b = readExact(in, 2);
        return (b[0] & 0xFF) | ((b[1] & 0xFF) << 8);
    }

    private static int readU32(InputStream in) throws IOException {
        byte[] b = readExact(in, 4);
        return (b[0] & 0xFF) | ((b[1] & 0xFF) << 8) | ((b[2] & 0xFF) << 16) | ((b[3] & 0xFF) << 24);
    }

    private static String readStr(InputStream in) throws IOException {
        int len = readU16(in);
        if (len > 16384) throw new IOException("TZF string too long");
        return new String(readExact(in, len), StandardCharsets.UTF_8);
    }

    private static void skipStr(InputStream in) throws IOException {
        int len = readU16(in);
        if (len > 16384) throw new IOException("TZF string too long");
        readExact(in, len);
    }

    static String languageName(String code, boolean en) {
        if (code == null) return "";
        String k = code.trim().toLowerCase(Locale.ROOT);
        switch (k) {
            case "ru": return en ? "Russian" : "Русский";
            case "en": return en ? "English" : "Английский";
            case "uk": return en ? "Ukrainian" : "Украинский";
            case "de": return en ? "German" : "Немецкий";
            case "fr": return en ? "French" : "Французский";
            case "es": return en ? "Spanish" : "Испанский";
            case "it": return en ? "Italian" : "Итальянский";
            case "pt": return en ? "Portuguese" : "Португальский";
            case "pl": return en ? "Polish" : "Польский";
            case "cs": return en ? "Czech" : "Чешский";
            case "sk": return en ? "Slovak" : "Словацкий";
            case "zh": case "zh-hans": return en ? "Chinese (Simplified)" : "Китайский (упр.)";
            case "zh-hant": return en ? "Chinese (Traditional)" : "Китайский (трад.)";
            case "yue": return en ? "Cantonese" : "Кантонский";
            case "ja": return en ? "Japanese" : "Японский";
            case "ja-hira": return en ? "Japanese (Hiragana)" : "Японский (хирагана)";
            case "ja-kana": return en ? "Japanese (Katakana)" : "Японский (катакана)";
            case "ko": return en ? "Korean" : "Корейский";
            case "tr": return en ? "Turkish" : "Турецкий";
            case "az": return en ? "Azerbaijani" : "Азербайджанский";
            case "ar": return en ? "Arabic" : "Арабский";
            case "kk": return en ? "Kazakh" : "Казахский";
            case "ky": return en ? "Kyrgyz" : "Киргизский";
            case "be": return en ? "Belarusian" : "Белорусский";
            case "uz": case "uz-latn": return en ? "Uzbek (Latin)" : "Узбекский (лат.)";
            case "uz-cyrl": return en ? "Uzbek (Cyrillic)" : "Узбекский (кир.)";
            case "uz-latin-russian": return en ? "Uzbek (Mixed)" : "Узбекский (смеш.)";
            case "ka": return en ? "Georgian" : "Грузинский";
            case "hy": return en ? "Armenian" : "Армянский";
            case "nl": return en ? "Dutch" : "Нидерландский";
            case "sv": return en ? "Swedish" : "Шведский";
            case "no": case "nb": return en ? "Norwegian (Bokmål)" : "Норвежский";
            case "nn": return en ? "Norwegian (Nynorsk)" : "Норвежский (нюнорск)";
            case "da": return en ? "Danish" : "Датский";
            case "is": return en ? "Icelandic" : "Исландский";
            case "af": return en ? "Afrikaans" : "Африкаанс";
            case "bg": return en ? "Bulgarian" : "Болгарский";
            case "sr": case "sr-cyrl": return en ? "Serbian (Cyrillic)" : "Сербский (кир.)";
            case "sr-latn": return en ? "Serbian (Latin)" : "Сербский (лат.)";
            case "hr": return en ? "Croatian" : "Хорватский";
            case "bs": return en ? "Bosnian" : "Боснийский";
            case "sl": return en ? "Slovenian" : "Словенский";
            case "mk": return en ? "Macedonian" : "Македонский";
            case "hu": return en ? "Hungarian" : "Венгерский";
            case "fi": return en ? "Finnish" : "Финский";
            case "et": return en ? "Estonian" : "Эстонский";
            case "lt": return en ? "Lithuanian" : "Литовский";
            case "lv": return en ? "Latvian" : "Латышский";
            case "ro": return en ? "Romanian" : "Румынский";
            case "sq": return en ? "Albanian" : "Албанский";
            case "el": return en ? "Greek" : "Греческий";
            case "he": return en ? "Hebrew" : "Иврит";
            case "fa": return en ? "Persian" : "Персидский";
            case "hi": return en ? "Hindi" : "Хинди";
            case "mr": return en ? "Marathi" : "Маратхи";
            case "ur": return en ? "Urdu" : "Урду";
            case "id": return en ? "Indonesian" : "Индонезийский";
            case "ms": return en ? "Malay" : "Малайский";
            case "vi": return en ? "Vietnamese" : "Вьетнамский";
            case "th": return en ? "Thai" : "Тайский";
            case "lo": return en ? "Lao" : "Лаосский";
            case "tt": return en ? "Tatar" : "Татарский";
            case "ba": return en ? "Bashkir" : "Башкирский";
            case "tg": return en ? "Tajik" : "Таджикский";
            case "tk": return en ? "Turkmen" : "Туркменский";
            case "mn": return en ? "Mongolian" : "Монгольский";
            case "bn": return en ? "Bengali" : "Бенгальский";
            case "ta": return en ? "Tamil" : "Тамильский";
            case "te": return en ? "Telugu" : "Телугу";
            case "kn": return en ? "Kannada" : "Каннада";
            case "ml": return en ? "Malayalam" : "Малаялам";
            case "gu": return en ? "Gujarati" : "Гуджарати";
            case "pa": return en ? "Punjabi" : "Панджаби";
            case "si": return en ? "Sinhala" : "Сингальский";
            case "or": return en ? "Odia" : "Одия";
            case "as": return en ? "Assamese" : "Ассамский";
            case "ku-kurmanji": return en ? "Kurdish (Kurmanji)" : "Курдский (курманджи)";
            case "ku-sorani": return en ? "Kurdish (Sorani)" : "Курдский (сорани)";
            case "my": return en ? "Burmese" : "Бирманский";
            case "km": return en ? "Khmer" : "Кхмерский";
            case "am": return en ? "Amharic" : "Амхарский";
            default: return code.toUpperCase(Locale.ROOT);
        }
    }

    private LangPacks() {}
}
