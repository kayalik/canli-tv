package tr.ev.kanallar;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Türk Kanalları: canlı TV oynatıcı.
 * - Üstte kanal bilgi çubuğu (numara, ad, tarih, CANLI, logo)
 * - OK / Sol: logolu kanal listesi; Yukarı/Aşağı veya CH+/-: kanal değiştir
 * - Rakam tuşları: kanal numarasıyla geçiş
 * - Arka planda kaynakları tarar, çalışan yeni kanalları listeye ekler (her 6 saatte)
 */
public class AnaActivity extends Activity {

    static final String[] LISTELER = {
            "https://iptv-org.github.io/iptv/countries/tr.m3u",
            "https://iptv-org.github.io/iptv/languages/tur.m3u",
    };
    static final long TARAMA_ARALIGI = 6 * 60 * 60 * 1000L;
    static final String UA = "Mozilla/5.0 (Linux; Android 11; Android TV) AppleWebKit/537.36 Chrome/120 Safari/537.36";

    // Renkler
    static final int PANEL = 0xF0263238, PANEL_ACIK = 0xFF37474F, VURGU = 0xFF1E88E5, KIRMIZI = 0xFFE53935, SOLUK = 0xFFB0BEC5;

    static class Kanal {
        String ad, url, referer, ua, logo, grup, extinf;
        String temizAd() { return ad.replaceAll("\\s*\\(.*?\\)|\\s*\\[.*?\\]", "").trim(); }
        int no;
        String kalite() {
            Matcher m = Pattern.compile("\\((\\d{3,4})p\\)").matcher(ad);
            if (!m.find()) return "";
            int p = Integer.parseInt(m.group(1));
            return p >= 2000 ? "4K" : p >= 1080 ? "FHD" : p >= 720 ? "HD" : "SD";
        }
    }

    final List<Kanal> kanallar = new ArrayList<>();
    final Handler ana = new Handler(Looper.getMainLooper());
    final ExecutorService logoIsci = Executors.newFixedThreadPool(4);
    final LruCache<String, Bitmap> logolar = new LruCache<>(300);
    final Set<String> yukleniyor = new HashSet<>();
    SharedPreferences ayar;
    ExoPlayer oynatici;
    PlayerView ekran;
    ListView liste;
    LinearLayout listePaneli;
    TextView listeBaslik;
    KanalAdaptoru adaptor;
    // Bilgi çubuğu
    LinearLayout cubuk;
    TextView cNumara, cAd, cTarih, cCanli, cKalite, cDurum;
    ImageView cLogo;
    TextView numaraKutusu, mesaj;
    int secili = 0;
    String yazilanNumara = "";
    // Kategoriler: "Tümü" + grup başlıkları; gorunen = listede gösterilen kanalların sırası
    final List<String> kategoriler = new ArrayList<>();
    int kategori = 0;
    final List<Integer> gorunen = new ArrayList<>();

    // TKGS (Türksat) sırası: kanal numarası = dizideki sıra
    static final String[] TKGS = {
            "TRT 1", "ATV", "Kanal D", "Show TV", "Star TV", "TV8", "NOW", "Kanal 7", "Beyaz TV", "360",
            "TRT Haber", "CNN Türk", "NTV", "Habertürk", "A Haber", "Halk TV", "Sözcü TV", "TV100", "Haber Global", "24 TV",
            "Ülke TV", "TGRT Haber", "Bloomberg HT", "Ekotürk", "CNBC-e", "A Para", "TRT 2", "TRT Belgesel", "TRT Çocuk", "Minika Çocuk",
            "TRT Spor", "TRT Spor Yıldız", "A Spor", "HT Spor", "TRT Müzik", "Kral Pop", "Power Türk", "Number One Türk", "Dream Türk", "TRT Türk",
            "TRT Avaz", "TRT Kurdî", "TRT Arabi", "TRT EBA", "Diyanet TV", "Lalegül TV", "DMAX", "TLC", "Teve2", "A2TV",
            "Show Türk", "Euro D", "Star Avrupa", "Kanal 7 Avrupa", "Cine 1", "Bi Kanal", "Flash Haber TV", "Tele 1", "Ekol TV",
            "Akit TV", "KRT", "Finans Türk TV", "A News", "TRT World", "TRT Diyanet Çocuk", "TRT EBA İlkokul", "TRT EBA Ortaokul", "TRT EBA Lise", "BRT 1",
    };
    // Ücretli (şifreli paket) kanallar: listeye hiç alınmaz, tarama da geri ekleyemez
    static final String[] UCRETLI = {
            "babytv", "disneyjr", "disneyjunior", "disneychannel", "fx", "nationalgeographic", "natgeo",
            "bbcfirst", "cartoonnetwork", "kanalddrama", "tivibu", "bein", "ssport", "exxen", "digiturk", "dsmart",
    };
    static final String[] ENGELLI_SUNUCU = { "saran-live.ercdn.net" };

    static boolean ucretli(Kanal k) {
        String a = anahtar(k.ad);
        for (String u : UCRETLI) if (u.equals("fx") ? a.equals("fx") : a.contains(u)) return true;
        try {
            String host = new URL(k.url).getHost();
            for (String h : ENGELLI_SUNUCU) if (h.equalsIgnoreCase(host)) return true;
        } catch (Exception ignored) { }
        return false;
    }

    static final Map<String, Integer> TKGS_NO = new HashMap<>();
    static {
        for (int i = 0; i < TKGS.length; i++) TKGS_NO.putIfAbsent(anahtar(TKGS[i]), i + 1);
    }

    /** Ad eşleştirme anahtarı: küçük harf, Türkçe harfler sadeleşmiş, parantezler/“TV”/boşluk yok. */
    static String anahtar(String ad) {
        String s = ad.replaceAll("\\s*\\(.*?\\)|\\s*\\[.*?\\]", "").toLowerCase(new Locale("tr"));
        s = s.replace('ç', 'c').replace('ğ', 'g').replace('ı', 'i').replace('ö', 'o').replace('ş', 's').replace('ü', 'u').replace('î', 'i').replace('â', 'a');
        s = s.replaceAll("\\b(tv|hd|sd|fhd)\\b", "").replaceAll("[^a-z0-9]", "");
        return s;
    }

    /** TKGS'de olanlar kendi numarasıyla başta; diğerleri alfabetik olarak sonrasında numaralanır. */
    static void sirala(List<Kanal> k) {
        for (Kanal x : k) { Integer n = TKGS_NO.get(anahtar(x.ad)); x.no = n == null ? 0 : n; }
        Collections.sort(k, (x, y) -> {
            if (x.no > 0 && y.no > 0) return x.no - y.no;
            if (x.no > 0) return -1;
            if (y.no > 0) return 1;
            return x.temizAd().compareToIgnoreCase(y.temizAd());
        });
        int sonraki = TKGS.length + 1;
        Set<Integer> kullanilan = new HashSet<>();
        for (Kanal x : k) {
            if (x.no > 0 && kullanilan.add(x.no)) continue;
            x.no = sonraki++;
        }
    }

    static final Map<String, String> TR = new HashMap<>();
    static {
        String[] c = {"News","Haber","General","Genel","Sports","Spor","Kids","Çocuk","Music","Müzik",
                "Entertainment","Eğlence","Documentary","Belgesel","Religious","Dini","Movies","Film",
                "Series","Dizi","Business","Ekonomi","Education","Eğitim","Lifestyle","Yaşam","Culture","Kültür",
                "Cooking","Yemek","Travel","Gezi","Shop","Alışveriş","Legislative","Meclis","Undefined","Diğer",
                "Outdoor","Doğa","Animation","Animasyon","Comedy","Komedi","Family","Aile","Classic","Klasik",
                "Science","Bilim","Weather","Hava Durumu","Auto","Otomobil","Public","Kamu","Relax","Rahatlama"};
        for (int i = 0; i < c.length; i += 2) TR.put(c[i], c[i + 1]);
    }

    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ayar = getSharedPreferences("ayar", MODE_PRIVATE);

        FrameLayout kok = new FrameLayout(this);
        kok.setBackgroundColor(Color.BLACK);

        ekran = new PlayerView(this);
        ekran.setUseController(false);
        ekran.setKeepScreenOn(true);
        kok.addView(ekran, new FrameLayout.LayoutParams(-1, -1));

        kok.addView(bilgiCubuguKur(), cubukYeri());
        FrameLayout.LayoutParams lpp = new FrameLayout.LayoutParams(dp(390), -1, Gravity.START);
        lpp.setMargins(dp(56), dp(27), 0, dp(20));
        kok.addView(listePaneliKur(), lpp);

        numaraKutusu = new TextView(this);
        numaraKutusu.setTextColor(Color.WHITE);
        numaraKutusu.setTextSize(56);
        numaraKutusu.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        numaraKutusu.setBackground(yuvarlak(PANEL, 8));
        numaraKutusu.setPadding(dp(24), dp(4), dp(24), dp(4));
        numaraKutusu.setVisibility(View.GONE);
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        np.setMargins(0, dp(24), dp(24), 0);
        kok.addView(numaraKutusu, np);

        mesaj = new TextView(this);
        mesaj.setTextColor(Color.WHITE);
        mesaj.setTextSize(18);
        mesaj.setBackground(yuvarlak(PANEL, 8));
        mesaj.setPadding(dp(20), dp(10), dp(20), dp(10));
        mesaj.setVisibility(View.GONE);
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        mp.setMargins(0, 0, 0, dp(40));
        kok.addView(mesaj, mp);

        setContentView(kok);

        oynatici = new ExoPlayer.Builder(this).build();
        ekran.setPlayer(oynatici);
        oynatici.addListener(new Player.Listener() {
            @Override public void onPlayerError(PlaybackException e) {
                cDurum.setText("Yayın açılamadı");
                cDurum.setTextColor(KIRMIZI);
                cubuguGoster(8000);
            }
            @Override public void onPlaybackStateChanged(int s) {
                if (s == Player.STATE_BUFFERING) { cDurum.setText("Yükleniyor…"); cDurum.setTextColor(SOLUK); }
                if (s == Player.STATE_READY) cDurum.setText("");
            }
        });

        // Önbellekteki son çalışan liste hemen açılır, tarama arka planda sürer
        try {
            File f = onbellek();
            if (f.exists()) listeyiKur(ayristir(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)));
        } catch (Exception ignored) { }
        if (kanallar.isEmpty()) mesajGoster("Kanallar taranıyor… İlk açılış bir dakika kadar sürebilir", 0);
        ana.post(tarayici);
    }

    // ---------- Arayüz ----------

    GradientDrawable yuvarlak(int renk, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(renk);
        g.setCornerRadius(dp(r));
        return g;
    }

    FrameLayout.LayoutParams cubukYeri() {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, dp(80), Gravity.TOP);
        p.setMargins(dp(120), dp(27), dp(120), 0);
        return p;
    }

    View bilgiCubuguKur() {
        cubuk = new LinearLayout(this);
        cubuk.setOrientation(LinearLayout.HORIZONTAL);
        cubuk.setGravity(Gravity.CENTER_VERTICAL);
        cubuk.setBackgroundColor(0xFF37474F);
        cubuk.setPadding(dp(18), 0, dp(30), 0);
        cubuk.setVisibility(View.GONE);

        cNumara = new TextView(this);
        cNumara.setTextColor(Color.WHITE);
        cNumara.setTextSize(46);
        cNumara.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        cNumara.setIncludeFontPadding(false);
        cNumara.setMinWidth(dp(52));
        cubuk.addView(cNumara);

        LinearLayout orta = new LinearLayout(this);
        orta.setOrientation(LinearLayout.VERTICAL);
        orta.setGravity(Gravity.CENTER_VERTICAL);
        orta.setPadding(dp(22), 0, dp(16), 0);

        cAd = new TextView(this);
        cAd.setTextColor(Color.WHITE);
        cAd.setTextSize(21);
        cAd.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        cAd.setSingleLine(true);
        cAd.setEllipsize(TextUtils.TruncateAt.END);
        orta.addView(cAd);

        LinearLayout alt = new LinearLayout(this);
        alt.setGravity(Gravity.CENTER_VERTICAL);
        alt.setPadding(0, dp(6), 0, 0);
        cTarih = yaziYap(17, Color.WHITE);
        cTarih.setTypeface(Typeface.create("sans-serif-condensed", Typeface.NORMAL));
        alt.addView(cTarih);
        cCanli = yaziYap(12, Color.WHITE);
        cCanli.setText("CANLI ●");
        cCanli.setTypeface(Typeface.DEFAULT_BOLD);
        cCanli.setPadding(dp(20), 0, 0, 0);
        alt.addView(cCanli);
        View cizgi = new View(this);
        cizgi.setBackgroundColor(VURGU);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(50), dp(3));
        cp.setMargins(dp(12), 0, 0, 0);
        alt.addView(cizgi, cp);
        cKalite = yaziYap(11, Color.WHITE);
        cKalite.setPadding(dp(6), 0, dp(6), 0);
        cKalite.setBackground(yuvarlak(PANEL_ACIK, 4));
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-2, -2);
        kp.setMargins(dp(14), 0, 0, 0);
        alt.addView(cKalite, kp);
        cDurum = yaziYap(13, SOLUK);
        cDurum.setPadding(dp(14), 0, 0, 0);
        alt.addView(cDurum);
        orta.addView(alt);
        cubuk.addView(orta, new LinearLayout.LayoutParams(0, -2, 1));

        cLogo = new ImageView(this);
        cLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cubuk.addView(cLogo, new LinearLayout.LayoutParams(dp(68), dp(44)));
        return cubuk;
    }

    TextView yaziYap(float boy, int renk) {
        TextView t = new TextView(this);
        t.setTextSize(boy);
        t.setTextColor(renk);
        t.setSingleLine(true);
        return t;
    }

    TextView okSol, okSag;

    View listePaneliKur() {
        listePaneli = new LinearLayout(this);
        listePaneli.setOrientation(LinearLayout.VERTICAL);
        listePaneli.setBackgroundColor(0xFF37474F);
        listePaneli.setVisibility(View.GONE);

        LinearLayout baslik = new LinearLayout(this);
        baslik.setGravity(Gravity.CENTER_VERTICAL);
        baslik.setPadding(dp(30), 0, dp(30), 0);
        okSol = yaziYap(34, Color.WHITE);
        okSol.setText("‹");
        okSol.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        baslik.addView(okSol);
        listeBaslik = yaziYap(30, Color.WHITE);
        listeBaslik.setGravity(Gravity.CENTER);
        listeBaslik.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        listeBaslik.setEllipsize(TextUtils.TruncateAt.END);
        baslik.addView(listeBaslik, new LinearLayout.LayoutParams(0, -2, 1));
        okSag = yaziYap(34, Color.WHITE);
        okSag.setText("›");
        okSag.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        baslik.addView(okSag);
        listePaneli.addView(baslik, new LinearLayout.LayoutParams(-1, dp(92)));

        liste = new ListView(this);
        liste.setDivider(null);
        liste.setSelector(new ColorDrawable(0xFF5F6F78));
        liste.setDrawSelectorOnTop(false);
        liste.setVerticalScrollBarEnabled(false);
        adaptor = new KanalAdaptoru();
        liste.setAdapter(adaptor);
        liste.setOnItemClickListener((p, v, i, id) -> { oynat(gorunen.get(i)); listeyiGizle(); });
        listePaneli.addView(liste, new LinearLayout.LayoutParams(-1, 0, 1));
        return listePaneli;
    }

    class KanalAdaptoru extends BaseAdapter {
        @Override public int getCount() { return gorunen.size(); }
        @Override public Object getItem(int i) { return kanallar.get(gorunen.get(i)); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View v, ViewGroup p) {
            LinearLayout satir;
            if (v == null) {
                satir = new LinearLayout(AnaActivity.this);
                satir.setGravity(Gravity.CENTER_VERTICAL);
                satir.setPadding(dp(14), 0, dp(14), 0);
                satir.setMinimumHeight(dp(44));
                TextView no = yaziYap(22, Color.WHITE);
                no.setTypeface(Typeface.create("sans-serif-condensed", Typeface.NORMAL));
                satir.addView(no, new LinearLayout.LayoutParams(dp(64), -2));
                TextView ad = yaziYap(22, Color.WHITE);
                ad.setTypeface(Typeface.create("sans-serif-condensed", Typeface.NORMAL));
                ad.setEllipsize(TextUtils.TruncateAt.END);
                satir.addView(ad, new LinearLayout.LayoutParams(0, -2, 1));
                v = satir;
            }
            satir = (LinearLayout) v;
            int gercek = gorunen.get(i);
            Kanal k = kanallar.get(gercek);
            int renk = gercek == secili ? 0xFF90CAF9 : Color.WHITE;
            TextView no = (TextView) satir.getChildAt(0), ad = (TextView) satir.getChildAt(1);
            no.setText(String.valueOf(k.no));
            no.setTextColor(renk);
            ad.setText(k.temizAd().toUpperCase(new Locale("tr")));
            ad.setTextColor(renk);
            return satir;
        }
    }

    static List<String> gruplar(Kanal k) {
        List<String> g = new ArrayList<>();
        if (k.grup != null) for (String x : k.grup.split(";")) {
            x = x.trim();
            if (!x.isEmpty()) g.add(TR.containsKey(x) ? TR.get(x) : x);
        }
        if (g.isEmpty()) g.add("Diğer");
        return g;
    }

    void kategorileriKur() {
        String eski = kategoriler.isEmpty() ? "Tümü" : kategoriler.get(kategori);
        Map<String, Integer> say = new HashMap<>();
        for (Kanal k : kanallar) for (String g : gruplar(k)) say.merge(g, 1, Integer::sum);
        List<String> ad = new ArrayList<>(say.keySet());
        Collections.sort(ad, (x, y) -> say.get(y) - say.get(x)); // en kalabalık kategori önce
        kategoriler.clear();
        kategoriler.add("Tümü");
        kategoriler.addAll(ad);
        kategori = Math.max(0, kategoriler.indexOf(eski));
        gorunenKur();
    }

    void gorunenKur() {
        gorunen.clear();
        String kat = kategoriler.isEmpty() ? "Tümü" : kategoriler.get(kategori);
        for (int i = 0; i < kanallar.size(); i++)
            if (kat.equals("Tümü") || gruplar(kanallar.get(i)).contains(kat)) gorunen.add(i);
        listeBaslik.setText(kat);
        adaptor.notifyDataSetChanged();
    }

    void kategoriDegistir(int yon) {
        if (kategoriler.isEmpty()) return;
        kategori = (kategori + yon + kategoriler.size()) % kategoriler.size();
        gorunenKur();
        int yer = gorunen.indexOf(secili);
        liste.setSelection(Math.max(0, yer));
        liste.requestFocus();
    }

    void logoKoy(ImageView iv, String adres) {
        iv.setImageBitmap(null);
        if (adres == null || adres.isEmpty()) return;
        Bitmap bm = logolar.get(adres);
        if (bm != null) { iv.setImageBitmap(bm); return; }
        synchronized (yukleniyor) { if (!yukleniyor.add(adres)) return; }
        logoIsci.execute(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(adres).openConnection();
                c.setConnectTimeout(5000);
                c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", UA);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = 1;
                Bitmap yeni;
                try (InputStream in = c.getInputStream()) { yeni = BitmapFactory.decodeStream(in, null, o); }
                if (yeni != null) {
                    if (yeni.getWidth() > 300) yeni = Bitmap.createScaledBitmap(yeni, 300, Math.max(1, yeni.getHeight() * 300 / yeni.getWidth()), true);
                    logolar.put(adres, yeni);
                    ana.post(() -> {
                        adaptor.notifyDataSetChanged();
                        if (!kanallar.isEmpty() && adres.equals(kanallar.get(secili).logo)) cLogo.setImageBitmap(logolar.get(adres));
                    });
                }
            } catch (Exception ignored) {
            } finally {
                synchronized (yukleniyor) { yukleniyor.remove(adres); }
            }
        });
    }

    final Runnable cubukGizle = () -> cubuk.setVisibility(View.GONE);

    void cubuguGoster(long sure) {
        if (kanallar.isEmpty()) return;
        Kanal k = kanallar.get(secili);
        cNumara.setText(String.valueOf(k.no));
        cAd.setText(k.temizAd());
        cTarih.setText(new SimpleDateFormat("HH:mm  ·  d MMMM yyyy", new Locale("tr")).format(new Date()));
        String kal = k.kalite();
        cKalite.setText(kal);
        cKalite.setVisibility(kal.isEmpty() ? View.GONE : View.VISIBLE);
        cLogo.setImageBitmap(null);
        logoKoy(cLogo, k.logo);
        cubuk.setVisibility(View.VISIBLE);
        ana.removeCallbacks(cubukGizle);
        ana.postDelayed(cubukGizle, sure);
    }

    final Runnable mesajGizle = () -> mesaj.setVisibility(View.GONE);

    void mesajGoster(String s, long sure) {
        mesaj.setText(s);
        mesaj.setVisibility(View.VISIBLE);
        ana.removeCallbacks(mesajGizle);
        if (sure > 0) ana.postDelayed(mesajGizle, sure);
    }

    void listeyiGoster() {
        if (kanallar.isEmpty()) return;
        listePaneli.setVisibility(View.VISIBLE);
        cubuk.setVisibility(View.GONE);
        adaptor.notifyDataSetChanged();
        liste.requestFocus();
        liste.setSelection(Math.max(0, gorunen.indexOf(secili)));
    }

    void listeyiGizle() { listePaneli.setVisibility(View.GONE); }

    // ---------- Oynatma ----------

    void oynat(int i) {
        if (kanallar.isEmpty()) return;
        secili = (i + kanallar.size()) % kanallar.size();
        Kanal k = kanallar.get(secili);
        ayar.edit().putString("sonUrl", k.url).apply();

        Map<String, String> h = new HashMap<>();
        if (k.referer != null) h.put("Referer", k.referer);
        DefaultHttpDataSource.Factory veri = new DefaultHttpDataSource.Factory()
                .setUserAgent(k.ua != null ? k.ua : UA)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(h);
        oynatici.setMediaSource(new DefaultMediaSourceFactory(veri)
                .createMediaSource(MediaItem.fromUri(Uri.parse(k.url))));
        oynatici.prepare();
        oynatici.setPlayWhenReady(true);
        cDurum.setText("Yükleniyor…");
        cDurum.setTextColor(SOLUK);
        cubuguGoster(5000);
        adaptor.notifyDataSetChanged();
    }

    // ---------- Liste ve tarama ----------

    File onbellek() { return new File(getFilesDir(), "kanallar.m3u"); }

    final Runnable tarayici = new Runnable() {
        @Override public void run() {
            new Thread(AnaActivity.this::tara).start();
            ana.postDelayed(this, TARAMA_ARALIGI);
        }
    };
    volatile boolean taraniyor = false;
    volatile boolean ilkTarama = false;
    long sonGosterim = 0; // önbellek yokken: kanallar bulundukça listeye eklenir

    /** Tüm kaynakları indirir, her linki test eder, çalışanlarla listeyi günceller. */
    void tara() {
        if (taraniyor) return;
        taraniyor = true;
        try {
            ilkTarama = !onbellek().exists();
            LinkedHashMap<String, Kanal> tum = new LinkedHashMap<>();
            for (String adres : LISTELER) {
                try { for (Kanal k : ayristir(indir(adres))) tum.putIfAbsent(k.url, k); }
                catch (Exception ignored) { }
            }
            if (tum.isEmpty()) {
                ana.post(() -> { if (kanallar.isEmpty()) mesajGoster("Kanal listesi alınamadı. İnternet bağlantısını kontrol edin.", 0); });
                return;
            }
            ExecutorService ex = Executors.newFixedThreadPool(16);
            List<Kanal> aday = new ArrayList<>(tum.values());
            // Önce ulusal (TKGS listesindeki) kanallar test edilsin: ilk açılışta en önemliler hemen gelsin
            sirala(aday);
            List<Future<Boolean>> sonuc = new ArrayList<>();
            for (Kanal k : aday) sonuc.add(ex.submit(() -> calisiyor(k)));
            LinkedHashMap<String, Kanal> calisan = new LinkedHashMap<>();
            for (int i = 0; i < aday.size(); i++) {
                try {
                    if (sonuc.get(i).get()) {
                        Kanal k = aday.get(i);
                        Kanal onceki = calisan.get(k.temizAd().toLowerCase());
                        if (onceki == null || (onceki.logo == null && k.logo != null)) calisan.put(k.temizAd().toLowerCase(), k);
                        if (ilkTarama) {
                            int n = calisan.size();
                            long simdi = System.currentTimeMillis();
                            if (n == 1 || simdi - sonGosterim > 2500) {
                                sonGosterim = simdi;
                                List<Kanal> parca = new ArrayList<>(calisan.values());
                                ana.post(() -> {
                                    listeyiKur(parca);
                                    mesajGoster("Kanallar taranıyor… " + parca.size() + " kanal bulundu", 0);
                                });
                            }
                        }
                    }
                } catch (Exception ignored) { }
            }
            ex.shutdown();
            List<Kanal> yeni = new ArrayList<>(calisan.values());
            Collections.sort(yeni, (x, y) -> x.temizAd().compareToIgnoreCase(y.temizAd()));
            if (yeni.isEmpty()) return;
            kaydet(yeni);
            ana.post(() -> {
                listeyiKur(yeni);
                if (ilkTarama) { ilkTarama = false; mesajGoster("Tarama bitti · " + yeni.size() + " kanal", 4000); }
            });
        } finally {
            taraniyor = false;
        }
    }

    static boolean calisiyor(Kanal k) {
        try {
            String metin = parcaIndir(k, k.url, 65536);
            if (metin == null) return false;
            if (!metin.contains("#EXTM3U")) return !metin.trim().startsWith("<");
            for (String s : metin.split("\n")) {
                s = s.trim();
                if (!s.isEmpty() && !s.startsWith("#"))
                    return parcaIndir(k, new URL(new URL(k.url), s).toString(), 1024) != null;
            }
        } catch (Exception ignored) { }
        return false;
    }

    static String parcaIndir(Kanal k, String adres, int sinir) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(adres).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", k.ua != null ? k.ua : UA);
            if (k.referer != null) c.setRequestProperty("Referer", k.referer);
            if (c.getResponseCode() != 200) return null;
            byte[] buf = new byte[sinir];
            int n = 0, r;
            try (InputStream in = c.getInputStream()) {
                while (n < sinir && (r = in.read(buf, n, sinir - n)) > 0) n += r;
            }
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : null;
        } catch (Exception e) {
            return null;
        }
    }

    void kaydet(List<Kanal> k) {
        StringBuilder sb = new StringBuilder("#EXTM3U\n");
        for (Kanal x : k) {
            sb.append(x.extinf).append('\n');
            if (x.referer != null) sb.append("#EXTVLCOPT:http-referrer=").append(x.referer).append('\n');
            if (x.ua != null) sb.append("#EXTVLCOPT:http-user-agent=").append(x.ua).append('\n');
            sb.append(x.url).append('\n');
        }
        try (FileOutputStream o = new FileOutputStream(onbellek())) {
            o.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { }
    }

    /** Listeyi ekrana koyar; izlenen kanal yeni listede de varsa onda kalır. */
    void listeyiKur(List<Kanal> k) {
        if (k.isEmpty()) return;
        sirala(k);
        String izlenen = kanallar.isEmpty() ? ayar.getString("sonUrl", null) : kanallar.get(secili).url;
        Set<String> eski = new HashSet<>();
        for (Kanal x : kanallar) eski.add(x.url);
        int eklenen = 0;
        for (Kanal x : k) if (!eski.contains(x.url)) eklenen++;
        boolean bosti = kanallar.isEmpty();

        kanallar.clear();
        kanallar.addAll(k);
        int yer = 0;
        for (int i = 0; i < k.size(); i++) if (k.get(i).url.equals(izlenen)) { yer = i; break; }
        kategorileriKur();
        if (bosti) {
            mesaj.setVisibility(View.GONE);
            oynat(yer);
        } else {
            secili = yer;
            if (eklenen > 0 && !ilkTarama) mesajGoster(eklenen + " yeni kanal eklendi · toplam " + k.size(), 5000);
        }
    }

    static String indir(String adres) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(adres).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", UA);
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
            String s;
            while ((s = r.readLine()) != null) sb.append(s).append('\n');
        }
        return sb.toString();
    }

    static String nitelik(String satir, String ad) {
        Matcher m = Pattern.compile(ad + "=\"([^\"]*)\"").matcher(satir);
        return m.find() && !m.group(1).isEmpty() ? m.group(1) : null;
    }

    static List<Kanal> ayristir(String metin) {
        List<Kanal> sonuc = new ArrayList<>();
        Kanal k = null;
        for (String s : metin.split("\n")) {
            s = s.trim();
            if (s.startsWith("#EXTINF")) {
                k = new Kanal();
                k.extinf = s;
                k.ad = s.substring(s.lastIndexOf(',') + 1).trim();
                k.logo = nitelik(s, "tvg-logo");
                k.grup = nitelik(s, "group-title");
            } else if (s.startsWith("#EXTVLCOPT:http-referrer=") && k != null) {
                k.referer = s.substring(s.indexOf('=') + 1);
            } else if (s.startsWith("#EXTVLCOPT:http-user-agent=") && k != null) {
                k.ua = s.substring(s.indexOf('=') + 1);
            } else if (!s.isEmpty() && !s.startsWith("#") && k != null) {
                k.url = s;
                if (!ucretli(k)) sonuc.add(k);
                k = null;
            }
        }
        return sonuc;
    }

    // ---------- Kumanda ----------

    final Runnable numarayaGit = () -> {
        numaraKutusu.setVisibility(View.GONE);
        try {
            int n = Integer.parseInt(yazilanNumara);
            for (int i = 0; i < kanallar.size(); i++) if (kanallar.get(i).no == n) { oynat(i); break; }
        } catch (Exception ignored) { }
        yazilanNumara = "";
    };

    @Override
    public boolean onKeyDown(int kod, KeyEvent e) {
        boolean acik = listePaneli.getVisibility() == View.VISIBLE;

        if (kod >= KeyEvent.KEYCODE_0 && kod <= KeyEvent.KEYCODE_9 && !kanallar.isEmpty()) {
            if (yazilanNumara.length() < 4) yazilanNumara += (kod - KeyEvent.KEYCODE_0);
            numaraKutusu.setText(yazilanNumara);
            numaraKutusu.setVisibility(View.VISIBLE);
            ana.removeCallbacks(numarayaGit);
            ana.postDelayed(numarayaGit, 1500);
            return true;
        }
        if (kod == KeyEvent.KEYCODE_BACK && acik && !kanallar.isEmpty()) { listeyiGizle(); return true; }
        if (kod == KeyEvent.KEYCODE_BACK && cubuk.getVisibility() == View.VISIBLE) { cubuk.setVisibility(View.GONE); return true; }
        if (acik && kod == KeyEvent.KEYCODE_DPAD_RIGHT) { kategoriDegistir(1); return true; }
        if (acik && kod == KeyEvent.KEYCODE_DPAD_LEFT) { kategoriDegistir(-1); return true; }
        if (!acik) {
            switch (kod) {
                case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_CHANNEL_UP:
                    oynat(secili - 1); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_CHANNEL_DOWN:
                    oynat(secili + 1); return true;
                case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_MENU:
                    listeyiGoster(); return true;
                case KeyEvent.KEYCODE_INFO: case KeyEvent.KEYCODE_DPAD_RIGHT:
                    cubuguGoster(6000); return true;
            }
        }
        return super.onKeyDown(kod, e);
    }

    @Override protected void onStop() { super.onStop(); oynatici.pause(); }
    @Override protected void onStart() { super.onStart(); if (oynatici != null && !kanallar.isEmpty()) oynatici.play(); }
    @Override protected void onDestroy() {
        super.onDestroy();
        ana.removeCallbacksAndMessages(null);
        logoIsci.shutdownNow();
        oynatici.release();
    }
}
