package com.yumi.lite;

import android.app.Activity;
import android.app.Dialog;
import android.app.ProgressDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.yumi.lite.model.Song;
import com.yumi.lite.store.FavoritesStore;
import com.yumi.lite.store.PlaylistStore;
import com.yumi.lite.store.RecentlyStore;

import java.util.ArrayList;
import java.util.List;

/** 极简版单 Activity：推荐 / 搜索 / 我的 三页 + 全屏播放页 + 队列抽屉。 */
public class LiteActivity extends Activity implements LitePlayerService.Listener {
    private static final int PAGE_HOME = 0;
    private static final int PAGE_SEARCH = 1;
    private static final int PAGE_MY = 2;
    private static final int PAGE_LIBRARY = PAGE_MY; // 兼容旧入口：曲库已并入“我的”
    private static final int PAGE_SETTINGS = 3;

    private static final String PREFS = "yumi_lite";
    private static final String KEY_MODE = "display_mode"; // 0 auto 1 phone 2 car
    private static final String KEY_EFFECT = "effect_mode";
    private static final String KEY_UNBLOCK = "unblock_base";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LitePlayerService service;
    private boolean bound;
    private int page = PAGE_HOME;
    private int libTab = 0;
    private String openPlaylist = "";
    private LiteRecommend.Catalog pendingCatalog;
    private boolean playerOpen;
    private boolean queueOpen;
    private boolean draggingSeek;
    private int effectMode;
    private LinearLayout recommendBox;
    private boolean recommendLoading;
    private int recommendGen;
    private boolean lyricOpen;
    private FrameLayout lyricOverlay;
    private LiteLyricView lyricView;
    private String lyricKey = "";
    private List<LiteLyric.Line> lyricLines;

    private FrameLayout root;
    private FrameLayout pageHost;
    private FrameLayout overlayLayer;
    private LinearLayout shell;
    private LinearLayout topbar;
    private TextView pageTitle;
    private TextView pageSubtitle;
    private TextView clock;
    private LinearLayout mini;
    private View miniHost;
    private ImageView miniCover;
    private TextView miniTitle;
    private TextView miniArtist;
    private ImageView miniPlay;
    private LinearLayout navBar;
    private int dockItemWidth = -1;
    private final List<LinearLayout> navItems = new ArrayList<LinearLayout>();

    private FrameLayout playerOverlay;
    private ImageView playerCover;
    private TextView playerTitle;
    private TextView playerArtist;
    private TextView playerAlbum;
    private TextView playerSource;
    private TextView playerLyric;
    private TextView playerTimeNow;
    private TextView playerTimeAll;
    private SeekBar playerSeek;
    private ImageView playerPlay;
    private ImageView playerFav;
    private TextView playerMode;
    private TextView playerQueueCount;

    private final Runnable tick = new Runnable() {
        public void run() {
            refreshState();
            ui.postDelayed(this, 450);
        }
    };

    private final ServiceConnection conn = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((LitePlayerService.LocalBinder) binder).getService();
            bound = true;
            service.setListener(LiteActivity.this);
            service.setEffect(effectMode);
            refreshMini();
            if (playerOpen) rebuildPlayer();
            if (pendingCatalog != null) {
                LiteRecommend.Catalog c = pendingCatalog;
                pendingCatalog = null;
                openCatalog(c);
            }
        }

        public void onServiceDisconnected(ComponentName name) {
            bound = false;
            service = null;
            refreshMini();
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        CloudAccount.attach(this);
        YLog.init(this);
        effectMode = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_EFFECT, 0);
        SourceHub.setUnblockBase(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_UNBLOCK, ""));
        root = new FrameLayout(this);
        root.setBackgroundColor(LiteKit.BG);
        root.addView(new LiteBackdrop(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlayLayer = new FrameLayout(this);
        buildShell();
        root.addView(overlayLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        showPage(PAGE_HOME);
        bindService(new Intent(this, LitePlayerService.class), conn, Context.BIND_AUTO_CREATE);
        ui.post(tick);
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (bound) {
            try { unbindService(conn); } catch (Throwable ignored) { }
        }
        super.onDestroy();
    }

    private boolean car() {
        int pref = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_MODE, 0);
        if (pref == 2) return true;
        if (pref == 1) return false;
        android.content.res.Configuration c = getResources().getConfiguration();
        return c.screenWidthDp >= 640 && c.screenWidthDp > c.screenHeightDp;
    }

    private int dp(float v) { return LiteKit.dp(this, v); }
    private int sp(float v) { return LiteKit.sp(this, v); }

    // ---------------- Shell ----------------

    private void buildShell() {
        shell = new LinearLayout(this);
        if (car()) buildCarShell(); else buildPhoneShell();
        root.addView(shell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void buildCarShell() {
        shell.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        rail.setPadding(dp(8), dp(14), dp(8), dp(14));
        rail.setBackgroundColor(0x66070A0E);
        shell.addView(rail, new LinearLayout.LayoutParams(dp(88), ViewGroup.LayoutParams.MATCH_PARENT));

        TextView logo = LiteKit.bold(this, "Y", 25, LiteKit.ACCENT_DARK);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(LiteKit.round(LiteKit.ACCENT, dp(13)));
        rail.addView(logo, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView brand = LiteKit.text(this, "LITE", 8.5f, LiteKit.DIM);
        brand.setGravity(Gravity.CENTER);
        LiteKit.spacing(brand, 0.18f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        rail.addView(brand, blp);

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(26);
        rail.addView(nav, nlp);
        navBar = nav;
        addNavItem(nav, "推荐", LiteIcons.HOME, PAGE_HOME, true);
        addNavItem(nav, "搜索", LiteIcons.SEARCH, PAGE_SEARCH, true);
        addNavItem(nav, "我的", LiteIcons.MINE, PAGE_MY, true);

        View flex = new View(this);
        rail.addView(flex, new LinearLayout.LayoutParams(1, 0, 1f));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        shell.addView(content, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        content.addView(buildTopbar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));
        pageHost = new FrameLayout(this);
        content.addView(pageHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        View carMini = buildMini();
        carMini.setBackgroundColor(0xE60C1117);
        carMini.setPadding(dp(18), dp(7), dp(18), dp(7));
        content.addView(carMini, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(70)));
    }

    private void buildPhoneShell() {
        shell.setOrientation(LinearLayout.VERTICAL);
        topbar = null;
        pageTitle = null;
        pageSubtitle = null;

        pageHost = new FrameLayout(this);
        shell.addView(pageHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        FrameLayout miniHost = new FrameLayout(this);
        this.miniHost = miniHost;
        miniHost.setVisibility(View.GONE);
        miniHost.setPadding(dp(14), dp(2), dp(14), dp(2));
        View phoneMini = buildMini();
        phoneMini.setPadding(dp(12), dp(5), dp(10), dp(5));
        phoneMini.setBackground(LiteKit.glass(this, 54, dp(18)));
        if (android.os.Build.VERSION.SDK_INT >= 21) phoneMini.setElevation(dp(8));
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54), Gravity.BOTTOM);
        miniHost.addView(phoneMini, mlp);
        shell.addView(miniHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));

        FrameLayout dockHost = new FrameLayout(this);
        dockHost.setPadding(dp(14), dp(2), dp(14), dp(10));
        FrameLayout dockShell = new FrameLayout(this);
        GradientDrawable dockBase = LiteKit.glass(this, 42, dp(22));
        GradientDrawable dockRim = new GradientDrawable();
        dockRim.setColor(0);
        dockRim.setCornerRadius(dp(22));
        dockRim.setStroke(dp(1), 0x1CFFFFFF);
        dockShell.setBackground(new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{dockBase, dockRim}));
        if (android.os.Build.VERSION.SDK_INT >= 21) dockShell.setElevation(dp(12));

        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setGravity(Gravity.CENTER);
        navBar.setPadding(dp(6), dp(4), dp(6), dp(4));
        int dockAvail = getResources().getDisplayMetrics().widthPixels - dp(28);
        dockItemWidth = Math.min(dp(104), dockAvail / 3);
        addDockItem(navBar, "推荐", LiteIcons.HOME, PAGE_HOME);
        addDockItem(navBar, "搜索", LiteIcons.SEARCH, PAGE_SEARCH);
        addDockItem(navBar, "我的", LiteIcons.MINE, PAGE_MY);
        dockShell.addView(navBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View sheen = new View(this);
        GradientDrawable sheenBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x00FFFFFF, 0x30FFFFFF, 0x00FFFFFF});
        sheenBg.setCornerRadius(dp(1));
        sheen.setBackground(sheenBg);
        FrameLayout.LayoutParams shlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1), Gravity.TOP);
        shlp.leftMargin = dp(20);
        shlp.rightMargin = dp(20);
        shlp.topMargin = dp(1);
        dockShell.addView(sheen, shlp);

        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        dlp.bottomMargin = dp(2);
        dockHost.addView(dockShell, dlp);
        dockShell.setAlpha(0f);
        dockShell.setTranslationY(dp(12));
        dockShell.animate().alpha(1f).translationY(0f).setDuration(280).start();
        shell.addView(dockHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(78)));
    }

    private void addDockItem(LinearLayout parent, String label, int iconType, final int target) {
        final LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(dp(4), dp(3), dp(4), dp(2));
        parent.addView(item, new LinearLayout.LayoutParams(
                dockItemWidth > 0 ? dockItemWidth : dp(96), dp(58)));
        ImageView ic = LiteKit.icon(this, iconType, LiteKit.DIM, 20);
        ic.setPadding(dp(7), dp(7), dp(7), dp(7));
        ic.setBackground(LiteKit.round(0x00000000, dp(17)));
        item.addView(ic, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView t = LiteKit.text(this, label, 8.5f, LiteKit.DIM);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(2);
        item.addView(t, lp);
        item.setTag(new Object[]{ic, t, Integer.valueOf(target)});
        LiteKit.press(item);
        item.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openTab(target); }
        });
        navItems.add(item);
    }

    private void addNavItem(LinearLayout parent, String label, int iconType, final int target,
                            boolean vertical) {
        final LinearLayout item = new LinearLayout(this);
        item.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(dp(6), dp(6), dp(6), dp(6));
        if (!vertical) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            parent.addView(item, lp);
        } else {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(60));
            lp.topMargin = dp(8);
            parent.addView(item, lp);
        }
        ImageView ic = LiteKit.icon(this, iconType, LiteKit.DIM, vertical ? 21 : 20);
        item.addView(ic, new LinearLayout.LayoutParams(
                vertical ? dp(22) : dp(20), vertical ? dp(22) : dp(20)));
        TextView t = LiteKit.text(this, label, vertical ? 9.5f : 10.5f, LiteKit.DIM);
        if (vertical) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(4);
            item.addView(t, lp);
        } else {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(4);
            item.addView(t, lp);
        }
        item.setTag(new Object[]{ic, t, Integer.valueOf(target)});
        LiteKit.press(item);
        item.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openTab(target); }
        });
        navItems.add(item);
    }

    private View buildTopbar() {
        topbar = new LinearLayout(this);
        topbar.setOrientation(LinearLayout.HORIZONTAL);
        topbar.setGravity(Gravity.CENTER_VERTICAL);
        topbar.setPadding(dp(22), dp(6), dp(18), dp(4));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        pageTitle = LiteKit.bold(this, "推荐", 20, LiteKit.TEXT);
        pageSubtitle = LiteKit.text(this, "轻一点，听得更久", 10.5f, LiteKit.WEAK);
        titles.addView(pageTitle);
        titles.addView(pageSubtitle);
        topbar.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clock = LiteKit.text(this, "", 10.5f, LiteKit.WEAK);
        clock.setGravity(Gravity.CENTER);
        topbar.addView(clock, new LinearLayout.LayoutParams(dp(74), dp(28)));

        ImageView search = LiteKit.icon(this, LiteIcons.SEARCH, LiteKit.TEXT, 19);
        search.setPadding(dp(7), dp(7), dp(7), dp(7));
        search.setBackground(LiteKit.glassSoft(this, dp(18)));
        LiteKit.press(search);
        search.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showPage(PAGE_SEARCH); }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(34), dp(34));
        slp.leftMargin = dp(8);
        topbar.addView(search, slp);

        ImageView gear = LiteKit.icon(this, LiteIcons.GEAR, LiteKit.DIM, 17);
        gear.setPadding(dp(8), dp(8), dp(8), dp(8));
        gear.setBackground(LiteKit.glassSoft(this, dp(17)));
        LiteKit.press(gear);
        gear.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showPage(PAGE_SETTINGS); }
        });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(34), dp(34));
        glp.leftMargin = dp(7);
        topbar.addView(gear, glp);
        return topbar;
    }

    private View buildMini() {
        mini = new LinearLayout(this);
        mini.setOrientation(LinearLayout.HORIZONTAL);
        mini.setGravity(Gravity.CENTER_VERTICAL);
        mini.setPadding(dp(12), dp(5), dp(10), dp(5));
        mini.setBackgroundColor(0x00000000);
        mini.setVisibility(View.GONE);

        miniCover = new ImageView(this);
        miniCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        miniCover.setImageBitmap(LiteKit.placeholder(this, dp(40)));
        mini.addView(miniCover, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(10);
        mini.addView(info, ilp);
        miniTitle = LiteKit.bold(this, "还没有播放", 12.5f, LiteKit.TEXT);
        miniArtist = LiteKit.text(this, "从搜索或我的曲库开始", 9.5f, LiteKit.WEAK);
        info.addView(miniTitle);
        info.addView(miniArtist);

        miniPlay = LiteKit.icon(this, LiteIcons.PLAY, LiteKit.TEXT, 18);
        miniPlay.setPadding(dp(8), dp(8), dp(8), dp(8));
        miniPlay.setBackground(LiteKit.round(0x1FFFFFFF, dp(17)));
        LiteKit.press(miniPlay);
        miniPlay.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (service != null) service.toggle(); }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(34), dp(34));
        plp.leftMargin = dp(4);
        mini.addView(miniPlay, plp);

        ImageView next = LiteKit.icon(this, LiteIcons.NEXT, LiteKit.DIM, 17);
        next.setPadding(dp(7), dp(7), dp(7), dp(7));
        LiteKit.press(next);
        next.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (service != null) service.next(false); }
        });
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(30), dp(30));
        nlp.leftMargin = dp(1);
        mini.addView(next, nlp);

        mini.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openPlayer(); }
        });
        return mini;
    }

    // ---------------- Page dispatch ----------------

    private void openTab(int target) {
        // 底部“我的”是回列表，不是重开当前歌单详情。
        if (target == PAGE_MY) openPlaylist = "";
        showPage(target);
    }

    private void showPage(int p) {
        page = p;
        if (p != PAGE_LIBRARY) openPlaylist = "";
        if (pageTitle != null) {
            if (p == PAGE_HOME) {
                pageTitle.setText("推荐");
                pageSubtitle.setText("轻一点，听得更久");
            } else if (p == PAGE_SEARCH) {
                pageTitle.setText("搜索");
                pageSubtitle.setText("网易云 / 酷狗 / 酷我 / QQ / 汽水");
            } else if (p == PAGE_LIBRARY) {
                pageTitle.setText("我的");
                pageSubtitle.setText("曲库、收藏与云同步");
            } else {
                pageTitle.setText("设置");
                pageSubtitle.setText("基础、显示与云同步");
            }
        }
        updateNav();
        if (pageHost == null) return;
        pageHost.removeAllViews();
        View v;
        if (p == PAGE_HOME) v = buildHome();
        else if (p == PAGE_SEARCH) v = buildSearch();
        else if (p == PAGE_LIBRARY) v = buildMy();
        else v = buildSettings();
        pageHost.addView(v, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pageHost.setAlpha(0f);
        pageHost.setTranslationY(dp(8));
        pageHost.animate().alpha(1f).translationY(0f).setDuration(180).start();
    }

    private void updateNav() {
        for (LinearLayout item : navItems) {
            Object[] tag = (Object[]) item.getTag();
            ImageView ic = (ImageView) tag[0];
            TextView t = (TextView) tag[1];
            int target = ((Integer) tag[2]).intValue();
            boolean on = target == page || (page == PAGE_SETTINGS && target == PAGE_MY);
            int iconType = target == PAGE_HOME ? LiteIcons.HOME
                    : target == PAGE_SEARCH ? LiteIcons.SEARCH : LiteIcons.MINE;
            if (car()) {
                ic.setImageBitmap(LiteIcons.icon(iconType, on ? LiteKit.ACCENT : LiteKit.DIM,
                        dp(21)));
                t.setTextColor(on ? LiteKit.ACCENT : LiteKit.DIM);
                item.setBackground(on ? LiteKit.round(0x1FD8FF57, dp(12)) : null);
            } else {
                ic.setImageBitmap(LiteIcons.icon(iconType,
                        on ? LiteKit.ACCENT_DARK : LiteKit.DIM, dp(20)));
                ic.setBackground(on ? LiteKit.round(LiteKit.ACCENT, dp(17))
                        : LiteKit.round(0x00000000, dp(17)));
                t.setTextColor(on ? LiteKit.ACCENT : LiteKit.DIM);
                item.setBackground(null);
            }
        }
    }

    private ScrollView scrollPage() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        return sv;
    }

    private LinearLayout pageBody(ScrollView sv) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(car() ? 24 : 20), dp(car() ? 10 : 6),
                dp(car() ? 24 : 20), dp(car() ? 34 : 24));
        sv.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return body;
    }

    /** 封面优先版的品牌行：左侧一个小荧光点，右侧只留一个必要入口。 */
    private LinearLayout brandLine(boolean search, boolean gear) {
        LinearLayout row = LiteKit.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(3), 0, dp(10));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View dot = new View(this);
        dot.setBackground(LiteKit.round(LiteKit.ACCENT, dp(3)));
        row.addView(dot, new LinearLayout.LayoutParams(dp(6), dp(6)));

        TextView yumi = LiteKit.bold(this, "YUMI", 13, LiteKit.TEXT);
        LinearLayout.LayoutParams ylp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ylp.leftMargin = dp(7);
        row.addView(yumi, ylp);

        TextView lite = LiteKit.text(this, "LITE  " + LiteUpdate.currentLabel(), 8.5f, LiteKit.WEAK);
        LiteKit.spacing(lite, 0.16f);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.leftMargin = dp(7);
        row.addView(lite, llp);

        View flex = new View(this);
        row.addView(flex, new LinearLayout.LayoutParams(0, 1, 1f));

        if (search) {
            ImageView s = roundIcon(LiteIcons.SEARCH, LiteKit.TEXT, 17);
            s.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showPage(PAGE_SEARCH); }
            });
            row.addView(s, new LinearLayout.LayoutParams(dp(34), dp(34)));
        }
        if (gear) {
            ImageView g = roundIcon(LiteIcons.GEAR, LiteKit.DIM, 17);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(34), dp(34));
            glp.leftMargin = search ? dp(7) : 0;
            g.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showPage(PAGE_SETTINGS); }
            });
            row.addView(g, glp);
        }
        return row;
    }

    private ImageView roundIcon(int type, int color, float sizeDp) {
        ImageView iv = LiteKit.icon(this, type, color, sizeDp);
        iv.setPadding(dp(8), dp(8), dp(8), dp(8));
        iv.setBackground(LiteKit.glassSoft(this, dp(17)));
        LiteKit.press(iv);
        return iv;
    }

    private LinearLayout pageHeading(String title, String sub) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(4), 0, dp(2));
        box.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView h = LiteKit.bold(this, title, car() ? 24 : 29, LiteKit.TEXT);
        box.addView(h);
        if (sub != null && sub.length() > 0) {
            TextView s = LiteKit.text(this, sub, 10.5f, LiteKit.DIM);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(4);
            box.addView(s, slp);
        }
        return box;
    }

    private LinearLayout backHeading(String title, String sub) {
        LinearLayout row = LiteKit.row(this);
        row.setPadding(0, dp(3), 0, dp(2));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ImageView back = roundIcon(LiteIcons.BACK, LiteKit.TEXT, 18);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showPage(PAGE_MY); }
        });
        row.addView(back, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout titleBox = pageHeading(title, sub);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        row.addView(titleBox, tlp);
        return row;
    }

    private View card(int radius) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        l.setBackground(LiteKit.glassSoft(this, dp(radius)));
        return l;
    }

    private TextView section(String text) {
        TextView t = LiteKit.bold(this, text, 13, LiteKit.TEXT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        lp.bottomMargin = dp(6);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView action(String text, View.OnClickListener l) {
        TextView t = LiteKit.text(this, text, 10.5f, LiteKit.ACCENT);
        t.setPadding(dp(8), dp(6), dp(4), dp(6));
        t.setOnClickListener(l);
        return t;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(0x0FFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(56);
        v.setLayoutParams(lp);
        return v;
    }

    private TextView pill(String text, boolean on, View.OnClickListener l) {
        TextView t = LiteKit.text(this, text, 11, on ? LiteKit.ACCENT_DARK : LiteKit.DIM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(7), dp(12), dp(7));
        t.setBackground(on ? LiteKit.round(LiteKit.ACCENT, dp(16))
                : LiteKit.round(0x14FFFFFF, dp(16)));
        LiteKit.press(t);
        t.setOnClickListener(l);
        return t;
    }

    private void emptyState(LinearLayout body, String title, String sub) {
        emptyState(body, title, sub, null, null);
    }

    private void emptyState(LinearLayout body, String title, String sub, String actionText,
                            View.OnClickListener actionListener) {
        LinearLayout box = (LinearLayout) card(22);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        body.addView(box, lp);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(18), dp(24), dp(18), dp(22));

        FrameLayout iconWrap = new FrameLayout(this);
        GradientDrawable iconBg = LiteKit.glassSoft(this, dp(24));
        iconWrap.setBackground(iconBg);
        ImageView note = LiteKit.icon(this, LiteIcons.NOTE, 0xCCD8FF57, 28);
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(dp(30), dp(30),
                Gravity.CENTER);
        iconWrap.addView(note, nlp);
        box.addView(iconWrap, new LinearLayout.LayoutParams(dp(64), dp(64)));

        TextView t = LiteKit.bold(this, title, 15, LiteKit.TEXT);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(12);
        box.addView(t, tlp);
        TextView s = LiteKit.text(this, sub, 10.5f, LiteKit.WEAK);
        s.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(3);
        box.addView(s, slp);
        if (actionText != null && actionListener != null) {
            TextView btn = pill(actionText, true, actionListener);
            btn.setPadding(dp(20), dp(8), dp(20), dp(8));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = dp(14);
            box.addView(btn, blp);
        }
    }

    // ---------------- Home ----------------

    private View buildHome() {
        ScrollView sv = scrollPage();
        LinearLayout body = pageBody(sv);

        if (!car()) {
            body.addView(brandLine(true, false));
            body.addView(pageHeading("推荐", "轻一点，听得更久"));
        }

        LinearLayout recHead = LiteKit.row(this);
        recHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = LiteKit.bold(this, "为你推荐", 12.5f, LiteKit.TEXT);
        recHead.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        recHead.addView(pill("换一批", false, new View.OnClickListener() {
            public void onClick(View v) { loadRecommend(true); }
        }));
        LinearLayout.LayoutParams rhlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rhlp.topMargin = dp(car() ? 4 : 16);
        body.addView(recHead, rhlp);

        recommendBox = new LinearLayout(this);
        recommendBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rblp.topMargin = dp(10);
        body.addView(recommendBox, rblp);
        loadRecommend(false);
        return sv;
    }

    private void addStat(LinearLayout parent, String num, String label, final int target, final int tab) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(8), dp(12), dp(8), dp(12));
        c.setBackground(LiteKit.glassSoft(this, dp(16)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = parent.getChildCount() == 2 ? 0 : dp(8);
        parent.addView(c, lp);
        TextView n = LiteKit.bold(this, num, 21, LiteKit.TEXT);
        c.addView(n);
        TextView t = LiteKit.text(this, label, 9.5f, LiteKit.WEAK);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(2);
        c.addView(t, tlp);
        LiteKit.press(c);
        c.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { libTab = tab; showPage(target); }
        });
    }

    private void loadRecommend(boolean force) {
        if (recommendBox == null || recommendLoading && !force) return;
        final int gen = ++recommendGen;
        recommendLoading = true;
        recommendBox.removeAllViews();
        TextView loading = LiteKit.text(this, "正在读取热门歌单…", 10.5f, LiteKit.WEAK);
        loading.setPadding(dp(4), dp(14), dp(4), dp(14));
        recommendBox.addView(loading);
        new Thread(new Runnable() {
            public void run() {
                final List<LiteRecommend.Catalog> list;
                final String err;
                try {
                    list = LiteRecommend.hotPlaylists(6);
                    err = null;
                } catch (Throwable t) {
                    final String message = t.getMessage();
                    ui.post(new Runnable() {
                        public void run() {
                            if (gen != recommendGen || recommendBox == null || recommendBox.getParent() == null) return;
                            recommendLoading = false;
                            showRecommendError(message);
                        }
                    });
                    return;
                }
                ui.post(new Runnable() {
                    public void run() {
                        if (gen != recommendGen || recommendBox == null || recommendBox.getParent() == null) return;
                        recommendLoading = false;
                        renderRecommend(list);
                    }
                });
            }
        }, "yumi-lite-recommend").start();
    }

    private void showRecommendError(String msg) {
        if (recommendBox == null || recommendBox.getParent() == null) return;
        recommendBox.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(14), dp(14), dp(14));
        box.setBackground(LiteKit.glassSoft(this, dp(16)));
        TextView t = LiteKit.bold(this, "推荐暂时没有加载出来", 12.5f, LiteKit.TEXT);
        box.addView(t);
        TextView s = LiteKit.text(this, (msg == null ? "网络不可用" : msg) + " · 点这里重试", 10, LiteKit.WEAK);
        s.setPadding(0, dp(5), 0, 0);
        s.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { loadRecommend(true); }
        });
        box.addView(s);
        recommendBox.addView(box);
    }

    private void renderRecommend(List<LiteRecommend.Catalog> list) {
        if (recommendBox == null) return;
        recommendBox.removeAllViews();
        if (list == null || list.isEmpty()) {
            showRecommendError("没有返回歌单");
            return;
        }

        final LiteRecommend.Catalog hero = list.get(0);
        recommendBox.addView(recommendHero(hero), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(car() ? 190 : 268)));

        LinearLayout head = LiteKit.row(this);
        TextView label = LiteKit.bold(this, "接下来", 12.5f, LiteKit.TEXT);
        head.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(action("换一批", new View.OnClickListener() {
            public void onClick(View v) { loadRecommend(true); }
        }));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(16);
        recommendBox.addView(head, hlp);

        int count = Math.min(car() ? 5 : 4, list.size() - 1);
        for (int i = 1; i <= count; i++) {
            recommendBox.addView(catalogRow(list.get(i)));
            if (i < count) recommendBox.addView(divider());
        }
    }

    private View recommendHero(final LiteRecommend.Catalog c) {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(LiteKit.round(0xFF10151B, dp(24)));

        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setImageBitmap(LiteKit.placeholder(this, dp(360)));
        frame.addView(cover, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LiteArt.load(cover, c.picUrl, dp(car() ? 520 : 380), dp(24));

        View shade = new View(this);
        GradientDrawable sg = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xF207090C, 0xB307090C, 0x2207090C, 0x0007090C});
        sg.setCornerRadius(dp(24));
        shade.setBackground(sg);
        frame.addView(shade, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = LiteKit.row(this);
        top.setPadding(dp(16), dp(14), dp(16), 0);
        TextView badge = LiteKit.bold(this, "YUMI PICK", 8.5f, LiteKit.ACCENT);
        LiteKit.spacing(badge, 0.16f);
        badge.setPadding(dp(9), dp(5), dp(9), dp(5));
        badge.setBackground(LiteKit.round(0xCC0A0D10, dp(11)));
        top.addView(badge);
        View flex = new View(this);
        top.addView(flex, new LinearLayout.LayoutParams(0, 1, 1f));
        TextView count = LiteKit.text(this, c.trackCount + " 首", 9.5f, 0xCCFFFFFF);
        top.addView(count);
        frame.addView(top, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP));

        LinearLayout bottom = LiteKit.row(this);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(dp(18), 0, dp(16), dp(16));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView name = LiteKit.bold(this, safe(c.name), car() ? 19 : 22, LiteKit.TEXT);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(name);
        TextView desc = LiteKit.text(this, safe(c.desc), 10, 0xCCD7E0E8);
        desc.setSingleLine(true);
        desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(4);
        info.addView(desc, dlp);
        bottom.addView(info, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final ImageView play = LiteKit.icon(this, LiteIcons.PLAY, LiteKit.ACCENT_DARK, 20);
        play.setPadding(dp(10), dp(10), dp(10), dp(10));
        play.setBackground(LiteKit.round(LiteKit.ACCENT, dp(22)));
        LiteKit.press(play);
        play.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openCatalog(c); }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(44), dp(44));
        plp.leftMargin = dp(12);
        bottom.addView(play, plp);
        frame.addView(bottom, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        LiteKit.press(frame);
        frame.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openCatalog(c); }
        });
        return frame;
    }

    private View catalogRow(final LiteRecommend.Catalog c) {
        LinearLayout row = LiteKit.row(this);
        row.setPadding(dp(2), dp(9), dp(2), dp(9));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setImageBitmap(LiteKit.placeholder(this, dp(44)));
        row.addView(cover, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LiteArt.load(cover, c.picUrl, dp(44), dp(10));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(11);
        row.addView(info, ilp);
        TextView name = LiteKit.bold(this, safe(c.name), 12.5f, LiteKit.TEXT);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(name);
        TextView desc = LiteKit.text(this, safe(c.desc), 9.5f, LiteKit.WEAK);
        desc.setSingleLine(true);
        desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(desc);

        ImageView more = LiteKit.icon(this, LiteIcons.CHEVRON, LiteKit.WEAK, 16);
        row.addView(more, new LinearLayout.LayoutParams(dp(26), dp(26)));
        LiteKit.press(row);
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openCatalog(c); }
        });
        return row;
    }

    private void openCatalog(final LiteRecommend.Catalog c) {
        if (c == null) return;
        // 冷启动时 Service 可能还没绑定完；先记住这次点击，连上后自动继续，
        // 否则用户点歌单只会看到“播放器还在准备”，看起来就是打不开。
        if (service == null) {
            pendingCatalog = c;
            toast("播放器准备中，马上打开「" + c.name + "」");
            return;
        }
        pendingCatalog = null;
        toast("正在载入「" + c.name + "」");
        new Thread(new Runnable() {
            public void run() {
                try {
                    final List<Song> songs = LiteRecommend.playlistSongs(c.id);
                    ui.post(new Runnable() {
                        public void run() {
                            if (service == null) {
                                pendingCatalog = c;
                                toast("播放器准备中，马上继续");
                                return;
                            }
                            if (songs == null || songs.isEmpty()) { toast("这个歌单没有歌曲"); return; }
                            service.playQueue(songs, 0);
                            openPlayer();
                            toast("已载入 " + songs.size() + " 首");
                        }
                    });
                } catch (Throwable t) {
                    final String message = t.getMessage();
                    ui.post(new Runnable() {
                        public void run() { toast("歌单载入失败：" + message); }
                    });
                }
            }
        }, "yumi-lite-catalog").start();
    }

    private View songRow(final Song song, final List<Song> queue, final int index) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(7), dp(4), dp(7));
        row.setBackgroundColor(Color.TRANSPARENT);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setImageBitmap(LiteKit.placeholder(this, dp(44)));
        row.addView(cover, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LiteArt.load(cover, song.picUrl, dp(44), dp(10));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(11);
        row.addView(info, ilp);
        TextView t = LiteKit.bold(this, safe(song.name), 13, LiteKit.TEXT);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(t);
        TextView a = LiteKit.text(this, safe(song.artist), 10.5f, LiteKit.DIM);
        a.setSingleLine(true);
        a.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(a);

        TextView meta = LiteKit.text(this, song.sourceName() + " · " + song.durationText(),
                9.5f, LiteKit.WEAK);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.rightMargin = dp(6);
        row.addView(meta, mlp);

        final boolean isFav = song.id != 0 && new FavoritesStore(this).isFav(song.id);
        final ImageView heart = LiteKit.icon(this, isFav ? LiteIcons.HEART : LiteIcons.HEART_OUTLINE,
                isFav ? 0xFFFF6B81 : 0x66FFFFFF, 18);
        heart.setPadding(dp(6), dp(6), dp(6), dp(6));
        LiteKit.press(heart);
        heart.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                FavoritesStore fs = new FavoritesStore(LiteActivity.this);
                if (fs.isFav(song.id)) fs.remove(song.id); else fs.add(song);
                heart.setImageBitmap(LiteIcons.icon(fs.isFav(song.id) ? LiteIcons.HEART
                        : LiteIcons.HEART_OUTLINE, fs.isFav(song.id) ? 0xFFFF6B81 : 0x66FFFFFF, dp(18)));
                toast(fs.isFav(song.id) ? "已收藏" : "已取消收藏");
            }
        });
        row.addView(heart, new LinearLayout.LayoutParams(dp(30), dp(30)));

        LiteKit.press(row);
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (service == null) { toast("播放器还在准备"); return; }
                service.playQueue(queue, index);
                openPlayer();
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                showSongMenu(song);
                return true;
            }
        });
        return row;
    }

    private String safe(String s) { return s == null || s.length() == 0 ? "未知" : s; }


    // ---------------- Search ----------------

    private View buildSearch() {
        ScrollView sv = scrollPage();
        LinearLayout body = pageBody(sv);
        if (!car()) {
            body.addView(pageHeading("搜索", "网易云 / 酷狗 / 酷我 / QQ / 汽水"));
        }

        LinearLayout bar = LiteKit.row(this);
        bar.setBackground(LiteKit.glass(this, 0x18, dp(18)));
        bar.setPadding(dp(12), dp(3), dp(4), dp(3));
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(13);
        input.setTextColor(LiteKit.TEXT);
        input.setHintTextColor(0x66FFFFFF);
        input.setHint("搜索歌曲、歌手或专辑");
        input.setBackground(null);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setPadding(dp(4), dp(9), dp(4), dp(9));
        bar.addView(input, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView go = LiteKit.bold(this, "搜索", 11.5f, LiteKit.ACCENT_DARK);
        go.setGravity(Gravity.CENTER);
        go.setPadding(dp(14), dp(9), dp(14), dp(9));
        go.setBackground(LiteKit.round(LiteKit.ACCENT, dp(16)));
        LiteKit.press(go);
        bar.addView(go);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.topMargin = dp(car() ? 0 : 12);
        body.addView(bar, barLp);

        final TextView status = LiteKit.text(this, "支持五个官方音源，自动选择可用结果。", 10.5f,
                LiteKit.WEAK);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(12);
        slp.bottomMargin = dp(4);
        body.addView(status, slp);

        final LinearLayout hotBox = new LinearLayout(this);
        hotBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(hotBox);
        LinearLayout hotLabel = LiteKit.row(this);
        TextView hotTitle = LiteKit.text(this, "热门搜索", 10.5f, LiteKit.WEAK);
        hotTitle.setPadding(0, dp(4), 0, dp(6));
        hotLabel.addView(hotTitle);
        hotBox.addView(hotLabel);
        LinearLayout hotRow1 = LiteKit.row(this);
        hotBox.addView(hotRow1);
        LinearLayout hotRow2 = LiteKit.row(this);
        LinearLayout.LayoutParams hr2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hr2lp.topMargin = dp(7);
        hotBox.addView(hotRow2, hr2lp);
        String[] hotWords = {"周杰伦", "林俊杰", "邓紫棋", "陈奕迅", "五月天", "薛之谦"};
        for (int hi = 0; hi < hotWords.length; hi++) {
            final String hw = hotWords[hi];
            TextView chip = pill(hw, false, new View.OnClickListener() {
                public void onClick(View v) {
                    input.setText(hw);
                    input.setSelection(hw.length());
                    go.performClick();
                }
            });
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (hi % 3 > 0) hlp.leftMargin = dp(7);
            (hi < 3 ? hotRow1 : hotRow2).addView(chip, hlp);
        }

        final LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        body.addView(results, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable[] runRef = new Runnable[1];
        final Runnable run = new Runnable() {
            public void run() {
                final String q = input.getText().toString().trim();
                if (q.length() == 0) {
                    toast("先输入关键词");
                    return;
                }
                hideIme(input);
                hotBox.setVisibility(View.GONE);
                status.setText("正在搜索  ·  " + q);
                results.removeAllViews();
                final TextView loading = LiteKit.text(LiteActivity.this, "正在连接音源…", 11,
                        LiteKit.DIM);
                loading.setGravity(Gravity.CENTER);
                loading.setPadding(0, dp(24), 0, dp(24));
                results.addView(loading);
                new Thread(new Runnable() {
                    public void run() {
                        List<Song> list = null;
                        String err = "";
                        try { list = SourceHub.search(q); } catch (Throwable t) {
                            err = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                        }
                        final List<Song> found = list;
                        final String error = err;
                        ui.post(new Runnable() {
                            public void run() {
                                results.removeAllViews();
                                if (error.length() > 0) {
                                    status.setText("搜索失败  ·  " + error);
                                    TextView retry = action("再试一次", new View.OnClickListener() {
                                        public void onClick(View v) { if (runRef[0] != null) runRef[0].run(); }
                                    });
                                    results.addView(retry);
                                    return;
                                }
                                if (found == null || found.isEmpty()) {
                                    status.setText("没有找到  ·  " + q);
                                    emptyState(results, "换个关键词试试", "试试歌手名，或者少写几个字");
                                    return;
                                }
                                status.setText("找到 " + found.size() + " 首  ·  " + q);
                                for (int i = 0; i < found.size(); i++) {
                                    results.addView(songRow(found.get(i), found, i));
                                    if (i < found.size() - 1) results.addView(divider());
                                }
                            }
                        });
                    }
                }).start();
            }
        };
        runRef[0] = run;
        go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { run.run(); }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    run.run();
                    return true;
                }
                return false;
            }
        });
        return sv;
    }

    private void hideIme(View v) {
        try {
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            im.hideSoftInputFromWindow(v.getWindowToken(), 0);
        } catch (Throwable ignored) { }
    }


    // ---------------- Library ----------------

    private View buildMy() {
        ScrollView sv = scrollPage();
        LinearLayout body = pageBody(sv);
        if (openPlaylist != null && openPlaylist.length() > 0) {
            buildPlaylistDetail(body, openPlaylist);
            return sv;
        }

        if (!car()) {
            body.addView(brandLine(false, true));
            body.addView(pageHeading("我的", "曲库、收藏与云同步"));
        }

        final List<Song> favs = new FavoritesStore(this).getAll();
        final List<Song> recents = new RecentlyStore(this).getAll();
        PlaylistStore ps = new PlaylistStore(this);
        final List<String> names = ps.names();

        addProfile(body);

        LinearLayout libHead = LiteKit.row(this);
        libHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = LiteKit.bold(this, "我的曲库", car() ? 17 : 20, LiteKit.TEXT);
        libHead.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView total = LiteKit.text(this, favs.size() + " 收藏 · " + recents.size() + " 最近 · "
                + names.size() + " 歌单", 9.5f, LiteKit.WEAK);
        libHead.addView(total);
        LinearLayout.LayoutParams lhlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lhlp.topMargin = dp(18);
        body.addView(libHead, lhlp);

        body.addView(libraryTabs(favs.size(), recents.size(), names.size()));

        if (libTab == 2) {
            body.addView(libraryHeader("我的歌单 · " + names.size(), "+ 新建",
                    new View.OnClickListener() {
                        public void onClick(View v) { newPlaylistDialog(); }
                    }));
            if (names.isEmpty()) {
                emptyState(body, "还没有歌单", "把喜欢的歌收进自己的歌单", "新建歌单",
                        new View.OnClickListener() {
                            public void onClick(View v) { newPlaylistDialog(); }
                        });
            } else {
                body.addView(playlistShelf(names, ps));
                for (int i = 0; i < names.size(); i++) {
                    body.addView(playlistRow(names.get(i), ps));
                }
            }
            return sv;
        }

        final List<Song> list = libTab == 0 ? favs : recents;
        String titleText = libTab == 0 ? "收藏" : "最近播放";
        body.addView(libraryHeader(titleText + " · " + list.size() + " 首",
                list.isEmpty() ? null : "播放全部", new View.OnClickListener() {
                    public void onClick(View v) {
                        if (service == null) { toast("播放器还在准备"); return; }
                        service.playQueue(list, 0);
                        openPlayer();
                    }
                }));
        if (list.isEmpty()) {
            emptyState(body, libTab == 0 ? "还没有收藏" : "还没有播放记录",
                    libTab == 0 ? "在播放页点一下爱心，就会出现在这里" : "搜索一首歌，开始你的播放记录",
                    "去搜索", new View.OnClickListener() {
                        public void onClick(View v) { showPage(PAGE_SEARCH); }
                    });
        } else {
            for (int i = 0; i < list.size(); i++) {
                body.addView(songRow(list.get(i), list, i));
                if (i < list.size() - 1) body.addView(divider());
            }
        }
        return sv;
    }

    /** 我的页顶部只留一行账号状态，不再叠一张大账号卡。 */
    private void addProfile(LinearLayout body) {
        final boolean logged = LiteCloud.loggedIn(this);
        LinearLayout row = LiteKit.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(8), dp(2), dp(10));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout avatar = new FrameLayout(this);
        avatar.setBackground(LiteKit.round(0x1FD8FF57, dp(24)));
        if (logged) {
            String nick = LiteCloud.nick(this);
            String letter = nick != null && nick.length() > 0 ? nick.substring(0, 1) : "Y";
            TextView initial = LiteKit.bold(this, letter, 18, LiteKit.ACCENT);
            initial.setGravity(Gravity.CENTER);
            avatar.addView(initial, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            ImageView mine = LiteKit.icon(this, LiteIcons.MINE, LiteKit.DIM, 22);
            FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(dp(22), dp(22),
                    Gravity.CENTER);
            avatar.addView(mine, mlp);
        }
        row.addView(avatar, new LinearLayout.LayoutParams(dp(46), dp(46)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(12);
        row.addView(info, ilp);
        String name = logged ? (LiteCloud.nick(this).length() > 0
                ? LiteCloud.nick(this) : "YUMI 用户") : "未登录";
        info.addView(LiteKit.bold(this, name, 15.5f, LiteKit.TEXT));
        String sub = logged ? ("ID " + LiteCloud.id(this) + "  ·  云同步已开启")
                : "登录后同步收藏、歌单与最近播放";
        TextView subT = LiteKit.text(this, sub, 9.5f, LiteKit.WEAK);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(3);
        info.addView(subT, slp);

        if (logged) {
            TextView sync = action("同步", new View.OnClickListener() {
                public void onClick(View v) { syncCloud(); }
            });
            row.addView(sync);
        } else {
            TextView login = pill("登录", true, new View.OnClickListener() {
                public void onClick(View v) { loginDialog(); }
            });
            login.setPadding(dp(14), dp(6), dp(14), dp(6));
            row.addView(login);
            TextView reg = action("注册", new View.OnClickListener() {
                public void onClick(View v) { registerDialog(); }
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.leftMargin = dp(2);
            row.addView(reg, rlp);
        }
        body.addView(row);
        body.addView(divider());
    }

    /** 歌单横向货架：只露出前三张封面，后面用行列表承接。 */
    private View playlistShelf(List<String> names, PlaylistStore ps) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = LiteKit.row(this);
        row.setPadding(0, dp(4), 0, dp(8));
        for (int i = 0; i < Math.min(3, names.size()); i++) {
            final String name = names.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            ImageView cover = new ImageView(this);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setImageBitmap(LiteKit.placeholder(this, dp(100)));
            card.addView(cover, new LinearLayout.LayoutParams(dp(100), dp(100)));
            String url = ps.coverOf(name);
            if (url != null && url.length() > 0) {
                LiteArt.load(cover, url, dp(100), dp(14));
            }
            TextView t = LiteKit.bold(this, name, 10.5f, LiteKit.TEXT);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    dp(100), ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(7);
            card.addView(t, tlp);
            TextView n = LiteKit.text(this, ps.songCount(name) + " 首", 9, LiteKit.WEAK);
            card.addView(n);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    dp(100), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) clp.leftMargin = dp(10);
            row.addView(card, clp);
            LiteKit.press(card);
            card.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openPlaylist = name; showPage(PAGE_MY); }
            });
        }
        hs.addView(row, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return hs;
    }

    private View libraryTabs(int favCount, int recentCount, int playlistCount) {
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setPadding(0, dp(8), 0, dp(2));
        addLibraryTab(track, "收藏", favCount, 0);
        addLibraryTab(track, "最近", recentCount, 1);
        addLibraryTab(track, "歌单", playlistCount, 2);
        return track;
    }

    private void addLibraryTab(LinearLayout track, String label, int count, final int tab) {
        final boolean on = libTab == tab;
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(9), dp(4), dp(9), 0);
        TextView t = LiteKit.bold(this, label, 11.5f, on ? LiteKit.ACCENT : LiteKit.DIM);
        t.setGravity(Gravity.CENTER);
        cell.addView(t);
        TextView n = LiteKit.text(this, String.valueOf(count), 9.2f,
                on ? LiteKit.ACCENT : LiteKit.WEAK);
        n.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(1);
        cell.addView(n, nlp);
        View underline = new View(this);
        underline.setBackgroundColor(on ? LiteKit.ACCENT : 0x00000000);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(dp(18), dp(2));
        ulp.topMargin = dp(6);
        cell.addView(underline, ulp);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (track.getChildCount() > 0) clp.leftMargin = dp(4);
        track.addView(cell, clp);
        LiteKit.press(cell);
        cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { libTab = tab; showPage(PAGE_MY); }
        });
    }

    private View libraryHeader(String title, String actionText, View.OnClickListener l) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(0, dp(18), 0, dp(6));
        h.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        h.addView(LiteKit.bold(this, title, 13, LiteKit.TEXT),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (actionText != null) h.addView(action(actionText, l));
        return h;
    }

    private View playlistRow(final String name, PlaylistStore ps) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(8), dp(8), dp(8));
        row.setBackground(LiteKit.glassSoft(this, dp(16)));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(8);
        row.setLayoutParams(rowLp);
        ImageView cover = new ImageView(this);
        cover.setImageBitmap(LiteKit.placeholder(this, dp(52)));
        row.addView(cover, new LinearLayout.LayoutParams(dp(52), dp(52)));
        String coverUrl = ps.coverOf(name);
        if (coverUrl != null && coverUrl.length() > 0) LiteArt.load(cover, coverUrl, dp(52), dp(12));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(12);
        row.addView(info, ilp);
        info.addView(LiteKit.bold(this, name, 14, LiteKit.TEXT));
        info.addView(LiteKit.text(this, ps.songCount(name) + " 首歌曲", 10.5f, LiteKit.DIM));
        ImageView more = LiteKit.icon(this, LiteIcons.CHEVRON, LiteKit.WEAK, 17);
        row.addView(more, new LinearLayout.LayoutParams(dp(26), dp(26)));
        LiteKit.press(row);
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openPlaylist = name; showPage(PAGE_LIBRARY); }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) { playlistMenu(name); return true; }
        });
        return row;
    }

    private void buildPlaylistDetail(LinearLayout body, final String name) {
        LinearLayout head = LiteKit.row(this);
        head.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ImageView back = LiteKit.icon(this, LiteIcons.BACK, LiteKit.TEXT, 20);
        back.setPadding(dp(7), dp(7), dp(7), dp(7));
        LiteKit.press(back);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openPlaylist = ""; showPage(PAGE_LIBRARY); }
        });
        head.addView(back, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView t = LiteKit.bold(this, name, 20, LiteKit.TEXT);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(6);
        head.addView(t, tlp);
        body.addView(head);

        PlaylistStore ps = new PlaylistStore(this);
        final List<Song> songs = ps.songsOf(name);
        TextView sub = LiteKit.text(this, songs.size() + " 首  ·  长按歌曲可移出歌单", 10.5f, LiteKit.WEAK);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(4);
        slp.bottomMargin = dp(8);
        body.addView(sub, slp);
        if (!songs.isEmpty()) {
            TextView all = LiteKit.bold(this, "播放全部", 11.5f, LiteKit.ACCENT_DARK);
            all.setGravity(Gravity.CENTER);
            all.setPadding(dp(14), dp(8), dp(14), dp(8));
            all.setBackground(LiteKit.round(LiteKit.ACCENT, dp(16)));
            LiteKit.press(all);
            all.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (service != null) { service.playQueue(songs, 0); openPlayer(); }
                }
            });
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alp.bottomMargin = dp(8);
            body.addView(all, alp);
        }
        if (songs.isEmpty()) {
            emptyState(body, "歌单还是空的", "在歌曲菜单里选择“添加到歌单”");
            return;
        }
        for (int i = 0; i < songs.size(); i++) {
            final int idx = i;
            View row = songRow(songs.get(i), songs, i);
            row.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    new PlaylistStore(LiteActivity.this).removeSong(name, songs.get(idx).id);
                    toast("已从歌单移除");
                    showPage(PAGE_LIBRARY);
                    return true;
                }
            });
            body.addView(row);
            if (i < songs.size() - 1) body.addView(divider());
        }
    }


    // ---------------- Settings ----------------

    private View buildSettings() {
        ScrollView sv = scrollPage();
        LinearLayout body = pageBody(sv);
        if (!car()) {
            body.addView(backHeading("设置", "基础、显示与云同步"));
        }

        body.addView(section("显示"));
        LinearLayout display = (LinearLayout) card(18);
        body.addView(display);
        display.addView(LiteKit.bold(this, "布局模式", 14, LiteKit.TEXT));
        display.addView(LiteKit.text(this, "自动会按屏幕宽度和横竖屏判断；也可以手动锁定。",
                10.5f, LiteKit.WEAK));
        LinearLayout modes = LiteKit.row(this);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(10);
        display.addView(modes, mlp);
        int pref = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_MODE, 0);
        modes.addView(pill("自动", pref == 0, new View.OnClickListener() {
            public void onClick(View v) { setDisplayMode(0); }
        }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        modes.addView(pill("手机", pref == 1, new View.OnClickListener() {
            public void onClick(View v) { setDisplayMode(1); }
        }), lp);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.leftMargin = dp(8);
        modes.addView(pill("车机", pref == 2, new View.OnClickListener() {
            public void onClick(View v) { setDisplayMode(2); }
        }), lp2);

        body.addView(section("音源"));
        LinearLayout source = (LinearLayout) card(18);
        body.addView(source);
        source.addView(LiteKit.bold(this, "官方接口优先", 14, LiteKit.TEXT));
        source.addView(LiteKit.text(this, "官方接口优先；网易云受限时按下方的解灰设置走兜底线路。",
                10.5f, LiteKit.WEAK));
        LinearLayout srcWrap = new LinearLayout(this);
        srcWrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swlp.topMargin = dp(10);
        source.addView(srcWrap, swlp);
        LinearLayout srcRow1 = LiteKit.row(this);
        srcWrap.addView(srcRow1);
        LinearLayout srcRow2 = LiteKit.row(this);
        LinearLayout.LayoutParams sr2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sr2lp.topMargin = dp(7);
        srcWrap.addView(srcRow2, sr2lp);
        final int curSrc = SourceHub.getPref();
        String[] names = {"自动", "网易云", "酷狗", "酷我", "QQ", "汽水"};
        for (int i = 0; i < names.length; i++) {
            final int val = i;
            TextView chip = pill(names[i], curSrc == i, new View.OnClickListener() {
                public void onClick(View v) {
                    SourceHub.setPref(val);
                    toast("音源已切换为 " + SourceHub.NAMES[val]);
                    showPage(PAGE_SETTINGS);
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i % 3 > 0) clp.leftMargin = dp(7);
            (i < 3 ? srcRow1 : srcRow2).addView(chip, clp);
        }

        addEffectSection(body);
        addUnblockSection(body);

        body.addView(section("云同步"));
        LinearLayout cloud = (LinearLayout) card(18);
        body.addView(cloud);
        boolean logged = LiteCloud.loggedIn(this);
        cloud.addView(LiteKit.bold(this, logged ? "已登录" : "未登录", 14,
                logged ? LiteKit.ACCENT : LiteKit.TEXT));
        String who = logged ? (LiteCloud.nick(this).length() > 0 ? LiteCloud.nick(this) : "YUMI 用户")
                + "  ·  ID " + LiteCloud.id(this) : "登录后可在多台设备之间同步收藏、歌单和最近播放。";
        TextView whoT = LiteKit.text(this, who, 10.5f, LiteKit.WEAK);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = dp(4);
        cloud.addView(whoT, wlp);
        LinearLayout cbtn = LiteKit.row(this);
        LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cblp.topMargin = dp(10);
        cloud.addView(cbtn, cblp);
        if (!logged) {
            cbtn.addView(pill("登录", true, new View.OnClickListener() {
                public void onClick(View v) { loginDialog(); }
            }));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = dp(8);
            cbtn.addView(pill("注册", false, new View.OnClickListener() {
                public void onClick(View v) { registerDialog(); }
            }), blp);
        } else {
            cbtn.addView(pill("立即同步", true, new View.OnClickListener() {
                public void onClick(View v) { syncCloud(); }
            }));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = dp(8);
            cbtn.addView(pill("退出", false, new View.OnClickListener() {
                public void onClick(View v) {
                    LiteCloud.logout(LiteActivity.this);
                    toast("已退出云账号");
                    showPage(PAGE_SETTINGS);
                }
            }), blp);
        }

        body.addView(section("存储"));
        LinearLayout storage = (LinearLayout) card(18);
        body.addView(storage);
        storage.addView(LiteKit.bold(this, "播放缓存", 14, LiteKit.TEXT));
        storage.addView(LiteKit.text(this, "在线歌曲会整首缓存到本机，二次播放不再走网络。",
                10.5f, LiteKit.WEAK));
        TextView clear = action("清理缓存", new View.OnClickListener() {
            public void onClick(View v) { clearCache(); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(6);
        storage.addView(clear, clp);

        addUpdateSection(body);

        body.addView(section("关于"));
        LinearLayout about = (LinearLayout) card(18);
        body.addView(about);
        about.addView(LiteKit.bold(this, "YUMI Lite " + LiteUpdate.currentLabel(), 15, LiteKit.TEXT));
        about.addView(LiteKit.text(this, "独立分仓 · 开源 · 不并入完整版\n搜索播放 / 歌词音效 / 解灰 / 手机车机 / 云同步",
                10.5f, LiteKit.DIM));
        TextView repo = LiteKit.text(this, "github.com/z915088581/yumi-music-lite", 10, LiteKit.ACCENT);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(8);
        about.addView(repo, rlp);
        repo.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://github.com/z915088581/yumi-music-lite")));
                } catch (Throwable ignored) { toast("请在浏览器打开仓库地址"); }
            }
        });
        return sv;
    }

    private void addEffectSection(LinearLayout body) {
        body.addView(section("音效"));
        LinearLayout fx = (LinearLayout) card(18);
        body.addView(fx);
        fx.addView(LiteKit.bold(this, "均衡器预设", 14, LiteKit.TEXT));
        fx.addView(LiteKit.text(this, "播放中切换立即生效；部分车机音频通道不支持时自动忽略。",
                10.5f, LiteKit.WEAK));
        final String[] names = {"关闭", "流行", "摇滚", "古典", "人声", "爵士", "电子", "低音"};
        LinearLayout row1 = LiteKit.row(this);
        LinearLayout.LayoutParams r1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1.topMargin = dp(10);
        fx.addView(row1, r1);
        LinearLayout row2 = LiteKit.row(this);
        LinearLayout.LayoutParams r2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2.topMargin = dp(7);
        fx.addView(row2, r2);
        for (int i = 0; i < names.length; i++) {
            final int val = i;
            TextView chip = pill(names[i], effectMode == i, new View.OnClickListener() {
                public void onClick(View v) { setEffectPreset(val); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i % 4 > 0) lp.leftMargin = dp(7);
            (i < 4 ? row1 : row2).addView(chip, lp);
        }
    }

    private void setEffectPreset(int n) {
        effectMode = n;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_EFFECT, n).apply();
        if (service != null) service.setEffect(n);
        toast(n == 0 ? "音效已关闭" : "音效已切换");
        showPage(PAGE_SETTINGS);
    }

    private void addUnblockSection(LinearLayout body) {
        body.addView(section("解灰"));
        LinearLayout box = (LinearLayout) card(18);
        body.addView(box);
        box.addView(LiteKit.bold(this, "网易云 VIP / 版权曲", 14, LiteKit.TEXT));
        box.addView(LiteKit.text(this, "官方地址失败时优先走你填的 UnblockNeteaseMusic 兼容服务；留空使用内置兜底线路。只作用于网易云。",
                10.5f, LiteKit.WEAK));
        final EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextSize(12);
        e.setTextColor(LiteKit.TEXT);
        e.setHintTextColor(0x55FFFFFF);
        e.setHint("http://192.168.1.10:8080");
        e.setText(SourceHub.getUnblockBase());
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        e.setBackground(LiteKit.glassSoft(this, dp(12)));
        e.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = dp(10);
        box.addView(e, elp);
        LinearLayout btns = LiteKit.row(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(8);
        box.addView(btns, blp);
        btns.addView(pill("保存", true, new View.OnClickListener() {
            public void onClick(View v) {
                String raw = e.getText().toString().trim();
                SourceHub.setUnblockBase(raw);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(KEY_UNBLOCK, SourceHub.getUnblockBase()).apply();
                toast(SourceHub.hasUnblock() ? "解灰服务已保存" : "已改为内置解灰线路");
                showPage(PAGE_SETTINGS);
            }
        }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(7);
        btns.addView(pill("清空", false, new View.OnClickListener() {
            public void onClick(View v) {
                e.setText("");
                SourceHub.setUnblockBase("");
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(KEY_UNBLOCK, "").apply();
                toast("已改为内置解灰线路");
            }
        }), lp);
    }

    private void addUpdateSection(LinearLayout body) {
        body.addView(section("更新"));
        LinearLayout box = (LinearLayout) card(18);
        body.addView(box);
        box.addView(LiteKit.bold(this, "当前版本  " + LiteUpdate.currentLabel(), 14, LiteKit.TEXT));
        box.addView(LiteKit.text(this, "从本仓库的 update.json 检查新版本，下载后交给系统安装器；不会更新成完整版。",
                10.5f, LiteKit.WEAK));
        LinearLayout btns = LiteKit.row(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(10);
        box.addView(btns, blp);
        btns.addView(pill("检测更新", true, new View.OnClickListener() {
            public void onClick(View v) { checkUpdate(); }
        }));
    }

    private void checkUpdate() {
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setMessage("正在检查更新…");
        pd.setCancelable(false);
        pd.show();
        LiteUpdate.check(new LiteUpdate.CheckCallback() {
            public void onResult(final LiteUpdate.Info info, final String error) {
                ui.post(new Runnable() {
                    public void run() {
                        try { pd.dismiss(); } catch (Throwable ignored) { }
                        if (info == null) {
                            toast("检查失败：" + (error == null ? "网络不可用" : error));
                            return;
                        }
                        if (!LiteUpdate.isNewer(info)) {
                            toast("已是最新版本 " + LiteUpdate.currentLabel());
                            return;
                        }
                        showUpdateDialog(info);
                    }
                });
            }
        });
    }

    private void showUpdateDialog(final LiteUpdate.Info info) {
        final Dialog d = darkDialog("发现新版本");
        LinearLayout panel = (LinearLayout) d.findViewById(734512);
        String sizeText = info.size <= 0 ? "大小未知"
                : info.size >= 1048576
                ? String.format(java.util.Locale.US, "%.1f MB", info.size / 1048576f)
                : Math.max(1, info.size / 1024) + " KB";
        panel.addView(LiteKit.text(this, "v" + info.versionName + "  ·  " + sizeText,
                11, LiteKit.ACCENT));
        TextView notes = LiteKit.text(this, info.notes.length() == 0 ? "稳定性与细节修复。" : info.notes,
                10.5f, LiteKit.DIM);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(8);
        panel.addView(notes, nlp);
        LinearLayout btns = LiteKit.row(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(14);
        panel.addView(btns, blp);
        View flex = new View(this);
        btns.addView(flex, new LinearLayout.LayoutParams(0, 1, 1f));
        btns.addView(dialogButton("稍后", false, new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        btns.addView(dialogButton("下载并安装", true, new View.OnClickListener() {
            public void onClick(View v) {
                d.dismiss();
                downloadUpdate(info);
            }
        }), lp);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            int width = Math.min(getResources().getDisplayMetrics().widthPixels - dp(36), dp(430));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private void downloadUpdate(final LiteUpdate.Info info) {
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setMessage("正在下载更新…");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        if (info.size <= 0) pd.setIndeterminate(true);
        pd.show();
        LiteUpdate.download(this, info, new LiteUpdate.DownloadCallback() {
            public void onProgress(final int percent, final long done, final long total) {
                ui.post(new Runnable() {
                    public void run() {
                        if (percent >= 0) {
                            pd.setIndeterminate(false);
                            pd.setProgress(percent);
                        }
                    }
                });
            }

            public void onDone(final java.io.File apk) {
                ui.post(new Runnable() {
                    public void run() {
                        try { pd.dismiss(); } catch (Throwable ignored) { }
                        String bad = LiteUpdate.verifyApk(LiteActivity.this, apk);
                        if (bad != null) { toast(bad); return; }
                        String err = LiteUpdate.install(LiteActivity.this, apk);
                        if (err != null) {
                            toast("安装器未启动：" + err);
                            LiteUpdate.openInstallSettings(LiteActivity.this);
                        }
                    }
                });
            }

            public void onError(final String message) {
                ui.post(new Runnable() {
                    public void run() {
                        try { pd.dismiss(); } catch (Throwable ignored) { }
                        toast("下载失败：" + message);
                    }
                });
            }
        });
    }

    private void setDisplayMode(int mode) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_MODE, mode).apply();
        recreate();
    }

    private void clearCache() {
        new Thread(new Runnable() {
            public void run() {
                deleteTree(new java.io.File(getCacheDir(), "stream"));
                deleteTree(new java.io.File(getCacheDir(), "art"));
                ui.post(new Runnable() {
                    public void run() { toast("缓存已清理"); }
                });
            }
        }).start();
    }

    private void deleteTree(java.io.File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            java.io.File[] children = f.listFiles();
            if (children != null) for (java.io.File c : children) deleteTree(c);
        }
        try { f.delete(); } catch (Throwable ignored) { }
    }


    // ---------------- Dialogs / cloud ----------------

    private interface TextCallback { void onText(String text); }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private TextView dialogButton(String text, final boolean accent, final View.OnClickListener l) {
        TextView t = LiteKit.bold(this, text, 12, accent ? LiteKit.ACCENT_DARK : LiteKit.TEXT);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(10), dp(16), dp(10));
        t.setBackground(LiteKit.round(accent ? LiteKit.ACCENT : 0x1FFFFFFF, dp(18)));
        LiteKit.press(t);
        t.setOnClickListener(l);
        return t;
    }

    private Dialog darkDialog(String title) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(16));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF21A2129, 0xF20E1319});
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), 0x24FFFFFF);
        panel.setBackground(bg);
        panel.setId(734512);
        TextView t = LiteKit.bold(this, title, 16, LiteKit.TEXT);
        panel.addView(t);
        d.setContentView(panel);
        d.setCanceledOnTouchOutside(true);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setDimAmount(0.55f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        return d;
    }

    private void inputDialog(String title, String hint, String initial, boolean password,
                             final TextCallback cb) {
        final Dialog d = darkDialog(title);
        LinearLayout panel = (LinearLayout) d.findViewById(734512);
        final EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextSize(14);
        e.setTextColor(LiteKit.TEXT);
        e.setHintTextColor(0x55FFFFFF);
        e.setHint(hint);
        e.setText(initial == null ? "" : initial);
        e.setInputType(password ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT);
        e.setBackground(LiteKit.glassSoft(this, dp(12)));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = dp(12);
        panel.addView(e, elp);
        LinearLayout btns = LiteKit.row(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(12);
        panel.addView(btns, blp);
        View flex = new View(this);
        btns.addView(flex, new LinearLayout.LayoutParams(0, 1, 1f));
        btns.addView(dialogButton("取消", false, new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        }));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = dp(8);
        btns.addView(dialogButton("确定", true, new View.OnClickListener() {
            public void onClick(View v) {
                String s = e.getText().toString().trim();
                if (s.length() == 0) { toast("不能为空"); return; }
                d.dismiss();
                cb.onText(s);
            }
        }), plp);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            int width = Math.min(getResources().getDisplayMetrics().widthPixels - dp(36), dp(430));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        e.requestFocus();
        try {
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            im.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT);
        } catch (Throwable ignored) { }
    }

    private void newPlaylistDialog() {
        inputDialog("新建歌单", "给歌单起个名字", "", false, new TextCallback() {
            public void onText(String text) {
                if (new PlaylistStore(LiteActivity.this).add(text)) {
                    toast("歌单已创建");
                    libTab = 2;
                    showPage(PAGE_LIBRARY);
                } else {
                    toast("同名歌单已存在");
                }
            }
        });
    }

    private void playlistMenu(final String name) {
        final Dialog d = darkDialog(name);
        LinearLayout panel = (LinearLayout) d.findViewById(734512);
        panel.addView(option("重命名", new View.OnClickListener() {
            public void onClick(View v) {
                d.dismiss();
                inputDialog("重命名歌单", "新的名称", name, false, new TextCallback() {
                    public void onText(String text) {
                        new PlaylistStore(LiteActivity.this).rename(name, text);
                        showPage(PAGE_LIBRARY);
                    }
                });
            }
        }));
        panel.addView(option("删除歌单", new View.OnClickListener() {
            public void onClick(View v) {
                new PlaylistStore(LiteActivity.this).remove(name);
                d.dismiss();
                showPage(PAGE_LIBRARY);
            }
        }));
        d.show();
        Window w = d.getWindow();
        if (w != null) w.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(36), dp(430)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private TextView option(String text, View.OnClickListener l) {
        TextView t = LiteKit.text(this, text, 13, LiteKit.TEXT);
        t.setPadding(dp(8), dp(13), dp(8), dp(13));
        t.setBackgroundColor(0x08FFFFFF);
        LiteKit.press(t);
        t.setOnClickListener(l);
        return t;
    }

    private void showSongMenu(final Song song) {
        final Dialog d = darkDialog(safe(song.name));
        LinearLayout panel = (LinearLayout) d.findViewById(734512);
        final boolean fav = song.id != 0 && new FavoritesStore(this).isFav(song.id);
        panel.addView(option(fav ? "取消收藏" : "收藏这首歌", new View.OnClickListener() {
            public void onClick(View v) {
                FavoritesStore fs = new FavoritesStore(LiteActivity.this);
                if (fs.isFav(song.id)) fs.remove(song.id); else fs.add(song);
                d.dismiss();
                showPage(page);
            }
        }));
        panel.addView(option("添加到歌单", new View.OnClickListener() {
            public void onClick(View v) {
                d.dismiss();
                addToPlaylistDialog(song);
            }
        }));
        panel.addView(option("关闭", new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        }));
        d.show();
        Window w = d.getWindow();
        if (w != null) w.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(36), dp(430)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void addToPlaylistDialog(final Song song) {
        final Dialog d = darkDialog("添加到歌单");
        LinearLayout panel = (LinearLayout) d.findViewById(734512);
        PlaylistStore ps = new PlaylistStore(this);
        List<String> names = ps.names();
        for (final String n : names) {
            panel.addView(option(n + "  ·  " + ps.songCount(n) + " 首", new View.OnClickListener() {
                public void onClick(View v) {
                    boolean ok = new PlaylistStore(LiteActivity.this).addSong(n, song);
                    d.dismiss();
                    toast(ok ? "已加入 " + n : "这首歌已经在歌单里");
                }
            }));
        }
        panel.addView(option("+ 新建歌单", new View.OnClickListener() {
            public void onClick(View v) {
                d.dismiss();
                inputDialog("新建歌单", "给歌单起个名字", "", false, new TextCallback() {
                    public void onText(String text) {
                        PlaylistStore p = new PlaylistStore(LiteActivity.this);
                        if (p.add(text)) {
                            p.addSong(text, song);
                            toast("已创建并加入 " + text);
                        } else toast("同名歌单已存在");
                    }
                });
            }
        }));
        d.show();
        Window w = d.getWindow();
        if (w != null) w.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(36), dp(430)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void loginDialog() {
        final Dialog d = darkDialog("登录云账号");
        LinearLayout panel = (LinearLayout) d.findViewById(734512);
        final EditText id = field("8 位云账号 ID", false);
        final EditText pwd = field("密码", true);
        panel.addView(id);
        panel.addView(pwd);
        LinearLayout btns = LiteKit.row(this);
        panel.addView(btns);
        View flex = new View(this);
        btns.addView(flex, new LinearLayout.LayoutParams(0, 1, 1f));
        btns.addView(dialogButton("取消", false, new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        btns.addView(dialogButton("登录", true, new View.OnClickListener() {
            public void onClick(View v) {
                String a = id.getText().toString().trim();
                String p = pwd.getText().toString();
                if (a.length() == 0 || p.length() == 0) { toast("请输入 ID 和密码"); return; }
                d.dismiss();
                toast("正在登录…");
                LiteCloud.login(LiteActivity.this, a, p, new LiteCloud.Callback() {
                    public void done(boolean ok, String message) {
                        toast(message);
                        if (ok) showPage(page == PAGE_SETTINGS ? PAGE_SETTINGS : PAGE_MY);
                    }
                });
            }
        }), lp);
        d.show();
        Window w = d.getWindow();
        if (w != null) w.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(36), dp(430)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void registerDialog() {
        final Dialog d = darkDialog("注册云账号");
        LinearLayout panel = (LinearLayout) d.findViewById(734512);
        final EditText nick = field("昵称（可重复）", false);
        final EditText pwd = field("设置密码", true);
        panel.addView(nick);
        panel.addView(pwd);
        LinearLayout btns = LiteKit.row(this);
        panel.addView(btns);
        View flex = new View(this);
        btns.addView(flex, new LinearLayout.LayoutParams(0, 1, 1f));
        btns.addView(dialogButton("取消", false, new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        btns.addView(dialogButton("注册", true, new View.OnClickListener() {
            public void onClick(View v) {
                String n = nick.getText().toString().trim();
                String p = pwd.getText().toString();
                if (n.length() == 0 || p.length() < 4) { toast("昵称非空，密码至少 4 位"); return; }
                d.dismiss();
                toast("正在创建账号…");
                LiteCloud.register(LiteActivity.this, n, p, new LiteCloud.Callback() {
                    public void done(boolean ok, String message) {
                        toast(message);
                        if (ok) showPage(page == PAGE_SETTINGS ? PAGE_SETTINGS : PAGE_MY);
                    }
                });
            }
        }), lp);
        d.show();
        Window w = d.getWindow();
        if (w != null) w.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(36), dp(430)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private EditText field(String hint, boolean password) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextSize(14);
        e.setTextColor(LiteKit.TEXT);
        e.setHintTextColor(0x55FFFFFF);
        e.setHint(hint);
        e.setInputType(password ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT);
        e.setBackground(LiteKit.glassSoft(this, dp(12)));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        e.setLayoutParams(lp);
        return e;
    }

    private void syncCloud() {
        toast("正在同步…");
        LiteCloud.sync(this, new LiteCloud.Callback() {
            public void done(boolean ok, String message) {
                toast(message);
                if (ok) showPage(page == PAGE_SETTINGS ? PAGE_SETTINGS : PAGE_MY);
            }
        });
    }


    // ---------------- Player ----------------

    private void openPlayerOrPlay() {
        if (service != null && service.getCurrent() != null) openPlayer();
        else showPage(PAGE_SEARCH);
    }

    private void openPlayer() {
        if (service == null) { toast("播放器还在准备"); return; }
        if (service.getCurrent() == null) { toast("先选一首歌"); return; }
        if (playerOpen) return;
        playerOpen = true;
        rebuildPlayer();
        refreshState();
        final View v = playerOverlay;
        v.setAlpha(0f);
        v.setTranslationY(dp(30));
        v.animate().alpha(1f).translationY(0f).setDuration(220).start();
    }

    private void closePlayer() {
        if (!playerOpen) return;
        playerOpen = false;
        if (playerOverlay != null) {
            overlayLayer.removeView(playerOverlay);
            playerOverlay = null;
        }
        closeQueue();
        closeLyrics();
    }

    private void rebuildPlayer() {
        if (playerOverlay != null) {
            overlayLayer.removeView(playerOverlay);
            playerOverlay = null;
        }
        playerOverlay = new FrameLayout(this);
        playerOverlay.setBackgroundColor(0xFA07090C);
        playerOverlay.addView(new LiteBackdrop(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        playerOverlay.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(18), dp(8), dp(18), dp(4));
        col.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));
        ImageView close = LiteKit.icon(this, LiteIcons.BACK, LiteKit.TEXT, 20);
        close.setPadding(dp(8), dp(8), dp(8), dp(8));
        close.setBackground(LiteKit.round(0x16FFFFFF, dp(18)));
        LiteKit.press(close);
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { closePlayer(); }
        });
        top.addView(close, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView label = LiteKit.text(this, "正在播放", 9.5f, LiteKit.WEAK);
        LiteKit.spacing(label, 0.16f);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        llp.leftMargin = dp(12);
        top.addView(label, llp);
        TextView lyricBtn = LiteKit.text(this, "词", 10, LiteKit.DIM);
        lyricBtn.setPadding(dp(10), dp(7), dp(10), dp(7));
        lyricBtn.setBackground(LiteKit.glassSoft(this, dp(14)));
        LiteKit.press(lyricBtn);
        lyricBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showLyrics(); }
        });
        LinearLayout.LayoutParams lblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lblp.rightMargin = dp(6);
        top.addView(lyricBtn, lblp);
        playerQueueCount = LiteKit.text(this, "队列", 10, LiteKit.DIM);
        playerQueueCount.setPadding(dp(10), dp(7), dp(10), dp(7));
        playerQueueCount.setBackground(LiteKit.glassSoft(this, dp(14)));
        LiteKit.press(playerQueueCount);
        playerQueueCount.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showQueue(); }
        });
        top.addView(playerQueueCount);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(car() ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(dp(car() ? 26 : 18), dp(4), dp(car() ? 26 : 18), dp(8));
        col.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        int screenW = getResources().getDisplayMetrics().widthPixels;
        int coverSize = car() ? Math.min(dp(250), (int) (getResources().getDisplayMetrics().heightPixels * 0.46f))
                : Math.min((int) (screenW * 0.68f), dp(260));
        FrameLayout coverBox = new FrameLayout(this);
        coverBox.setPadding(dp(7), dp(7), dp(7), dp(7));
        GradientDrawable cb = LiteKit.glassSoft(this, dp(20));
        coverBox.setBackground(cb);
        playerCover = new ImageView(this);
        playerCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        playerCover.setImageBitmap(LiteKit.placeholder(this, coverSize));
        coverBox.addView(playerCover, new FrameLayout.LayoutParams(coverSize, coverSize));
        LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (car()) cblp.rightMargin = dp(30); else cblp.bottomMargin = dp(10);
        content.addView(coverBox, cblp);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(car() ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
        content.addView(info, car()
                ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        playerTitle = LiteKit.bold(this, "未播放", car() ? 25 : 21, LiteKit.TEXT);
        playerTitle.setSingleLine(true);
        playerTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        playerTitle.setGravity(car() ? Gravity.LEFT : Gravity.CENTER);
        info.addView(playerTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        playerArtist = LiteKit.text(this, "", 13, LiteKit.DIM);
        playerArtist.setSingleLine(true);
        playerArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        playerArtist.setGravity(car() ? Gravity.LEFT : Gravity.CENTER);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        al.topMargin = dp(4);
        info.addView(playerArtist, al);
        playerAlbum = LiteKit.text(this, "", 10, LiteKit.WEAK);
        playerAlbum.setSingleLine(true);
        playerAlbum.setEllipsize(android.text.TextUtils.TruncateAt.END);
        playerAlbum.setGravity(car() ? Gravity.LEFT : Gravity.CENTER);
        info.addView(playerAlbum);
        playerLyric = LiteKit.text(this, "", 10.5f, LiteKit.ACCENT);
        playerLyric.setSingleLine(true);
        playerLyric.setEllipsize(android.text.TextUtils.TruncateAt.END);
        playerLyric.setGravity(car() ? Gravity.LEFT : Gravity.CENTER);
        LinearLayout.LayoutParams lylp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lylp.topMargin = dp(7);
        info.addView(playerLyric, lylp);
        playerLyric.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showLyrics(); }
        });
        playerSource = LiteKit.text(this, "官方音源 · 在线", 10, LiteKit.ACCENT);
        playerSource.setGravity(car() ? Gravity.LEFT : Gravity.CENTER);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = dp(8);
        info.addView(playerSource, sl);

        LinearLayout times = LiteKit.row(this);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(12);
        info.addView(times, tlp);
        playerTimeNow = LiteKit.text(this, "0:00", 9.5f, LiteKit.WEAK);
        playerTimeAll = LiteKit.text(this, "0:00", 9.5f, LiteKit.WEAK);
        times.addView(playerTimeNow, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        times.addView(playerTimeAll);
        playerSeek = new SeekBar(this);
        LiteKit.styleSeek(playerSeek, LiteKit.ACCENT);
        info.addView(playerSeek, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(26)));
        playerSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) playerTimeNow.setText(format(progress));
            }
            public void onStartTrackingTouch(SeekBar seekBar) { draggingSeek = true; }
            public void onStopTrackingTouch(SeekBar seekBar) {
                draggingSeek = false;
                if (service != null) service.seekTo(seekBar.getProgress());
            }
        });

        LinearLayout ctrl = LiteKit.row(this);
        ctrl.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(4);
        info.addView(ctrl, clp);
        playerMode = LiteKit.text(this, "列表循环", 9.5f, LiteKit.WEAK);
        playerMode.setGravity(Gravity.CENTER);
        playerMode.setPadding(dp(8), dp(7), dp(8), dp(7));
        LiteKit.press(playerMode);
        playerMode.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (service != null) service.cycleMode(); }
        });
        ctrl.addView(playerMode, new LinearLayout.LayoutParams(dp(62), dp(36)));
        ImageView prev = LiteKit.icon(this, LiteIcons.PREV, LiteKit.TEXT, 23);
        prev.setPadding(dp(9), dp(9), dp(9), dp(9));
        LiteKit.press(prev);
        prev.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (service != null) service.prev(); }
        });
        ctrl.addView(prev, new LinearLayout.LayoutParams(dp(44), dp(44)));
        playerPlay = LiteKit.icon(this, LiteIcons.PLAY, LiteKit.ACCENT_DARK, 28);
        playerPlay.setPadding(dp(14), dp(14), dp(14), dp(14));
        GradientDrawable playBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFF4FFC0, 0xFFD8FF57, 0xFFA8C638});
        playBg.setShape(GradientDrawable.OVAL);
        playerPlay.setBackground(playBg);
        LiteKit.press(playerPlay);
        playerPlay.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (service != null) service.toggle(); }
        });
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(62), dp(62));
        pl.leftMargin = dp(6);
        pl.rightMargin = dp(6);
        ctrl.addView(playerPlay, pl);
        ImageView next = LiteKit.icon(this, LiteIcons.NEXT, LiteKit.TEXT, 23);
        next.setPadding(dp(9), dp(9), dp(9), dp(9));
        LiteKit.press(next);
        next.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (service != null) service.next(false); }
        });
        ctrl.addView(next, new LinearLayout.LayoutParams(dp(44), dp(44)));
        playerFav = LiteKit.icon(this, LiteIcons.HEART_OUTLINE, 0x88FFFFFF, 20);
        playerFav.setPadding(dp(8), dp(8), dp(8), dp(8));
        LiteKit.press(playerFav);
        playerFav.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Song s = service == null ? null : service.getCurrent();
                if (s == null) return;
                FavoritesStore fs = new FavoritesStore(LiteActivity.this);
                if (fs.isFav(s.id)) fs.remove(s.id); else fs.add(s);
                refreshState();
            }
        });
        ctrl.addView(playerFav, new LinearLayout.LayoutParams(dp(38), dp(38)));

        if (playerOverlay != null) {
            overlayLayer.addView(playerOverlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        refreshState();
    }

    private String format(int ms) {
        if (ms < 0) ms = 0;
        int s = ms / 1000;
        int m = s / 60;
        int r = s % 60;
        return m + ":" + (r < 10 ? "0" + r : String.valueOf(r));
    }

    private void showLyrics() {
        if (!playerOpen || service == null) return;
        if (lyricOpen) { closeLyrics(); return; }
        Song song = service.getCurrent();
        if (song == null) return;
        lyricOpen = true;
        lyricOverlay = new FrameLayout(this);
        lyricOverlay.setBackgroundColor(0xFA07090C);
        lyricOverlay.addView(new LiteBackdrop(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        lyricOverlay.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout top = LiteKit.row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(18), dp(10), dp(18), dp(4));
        col.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));
        ImageView close = LiteKit.icon(this, LiteIcons.BACK, LiteKit.TEXT, 20);
        close.setPadding(dp(8), dp(8), dp(8), dp(8));
        close.setBackground(LiteKit.round(0x16FFFFFF, dp(18)));
        LiteKit.press(close);
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { closeLyrics(); }
        });
        top.addView(close, new LinearLayout.LayoutParams(dp(36), dp(36)));
        LinearLayout titleWrap = new LinearLayout(this);
        titleWrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams twlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        twlp.leftMargin = dp(12);
        top.addView(titleWrap, twlp);
        TextView title = LiteKit.bold(this, safe(song.name), 15, LiteKit.TEXT);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleWrap.addView(title);
        titleWrap.addView(LiteKit.text(this, safe(song.artist) + "  ·  歌词", 10, LiteKit.WEAK));
        lyricView = new LiteLyricView(this);
        lyricView.setEmptyText(lyricLines == null ? "正在加载歌词…" : "暂无歌词");
        lyricView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { closeLyrics(); }
        });
        col.addView(lyricView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (lyricLines != null) lyricView.setLines(lyricLines);
        lyricView.setPosition(service.getPosition());
        overlayLayer.addView(lyricOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        updateLyricForSong(song);
    }

    private void closeLyrics() {
        if (!lyricOpen) return;
        lyricOpen = false;
        if (lyricOverlay != null) {
            overlayLayer.removeView(lyricOverlay);
            lyricOverlay = null;
        }
        lyricView = null;
    }

    private void updateLyricForSong(Song song) {
        if (song == null) return;
        final String key = song.source + "_" + song.playId();
        if (key.equals(lyricKey)) return;
        lyricKey = key;
        lyricLines = null;
        if (lyricView != null) {
            lyricView.setEmptyText("正在加载歌词…");
            lyricView.setLines(null);
        }
        if (playerLyric != null) playerLyric.setText("正在加载歌词…");
        final Song target = song;
        new Thread(new Runnable() {
            public void run() {
                List<LiteLyric.Line> parsed = new ArrayList<LiteLyric.Line>();
                try {
                    String[] raw = SourceHub.lyric(target);
                    if (raw != null && raw.length > 0) {
                        parsed = LiteLyric.parse(raw[0], raw.length > 1 ? raw[1] : null);
                    }
                } catch (Throwable ignored) { }
                final List<LiteLyric.Line> result = parsed;
                ui.post(new Runnable() {
                    public void run() {
                        if (!key.equals(lyricKey)) return;
                        lyricLines = result;
                        if (lyricView != null) {
                            lyricView.setEmptyText("暂无歌词");
                            lyricView.setLines(result);
                            if (service != null) lyricView.setPosition(service.getPosition());
                        }
                        if (playerLyric != null) {
                            String line = currentLyricLine(service == null ? 0 : service.getPosition());
                            playerLyric.setText(line.length() > 0 ? line
                                    : (result.isEmpty() ? "暂无歌词" : "♪"));
                        }
                    }
                });
            }
        }, "yumi-lite-lyric").start();
    }

    private String currentLyricLine(int pos) {
        if (lyricLines == null || lyricLines.isEmpty()) return "";
        int idx = LiteLyric.indexAt(lyricLines, pos);
        if (idx < 0 || idx >= lyricLines.size()) return "";
        return lyricLines.get(idx).text;
    }

    private void refreshState() {
        if (playerOpen && playerOverlay == null) return;
        Song song = service == null ? null : service.getCurrent();
        if (song == null) {
            if (mini != null) mini.setVisibility(View.GONE);
            if (miniHost != null) miniHost.setVisibility(View.GONE);
            if (playerOpen) closePlayer();
            return;
        }
        if (miniHost != null) miniHost.setVisibility(View.VISIBLE);
        if (mini != null) {
            mini.setVisibility(View.VISIBLE);
            miniTitle.setText(safe(song.name));
            miniArtist.setText(safe(song.artist) + "  ·  " + song.sourceName());
            miniPlay.setImageBitmap(LiteIcons.icon(service.isPlaying() ? LiteIcons.PAUSE : LiteIcons.PLAY,
                    LiteKit.TEXT, dp(18)));
            LiteArt.load(miniCover, song.picUrl, dp(40), dp(10));
        }
        if (playerOpen && playerOverlay != null) {
            playerTitle.setText(safe(song.name));
            playerArtist.setText(safe(song.artist));
            playerAlbum.setText(song.album == null || song.album.length() == 0 ? "未知专辑" : song.album);
            playerSource.setText(service.isLoading()
                    ? (service.isResolving() ? "正在解析音源…" : "正在缓存歌曲…")
                    : service.getError() != 0 ? service.getErrorText() : "官方音源 · " + song.sourceName());
            playerMode.setText(service.modeName());
            playerPlay.setImageBitmap(LiteIcons.icon(service.isPlaying() ? LiteIcons.PAUSE : LiteIcons.PLAY,
                    LiteKit.ACCENT_DARK, dp(28)));
            int dur = service.getDuration();
            int pos = service.getPosition();
            playerSeek.setMax(Math.max(1, dur));
            if (!draggingSeek) playerSeek.setProgress(Math.max(0, Math.min(pos, dur)));
            playerTimeNow.setText(format(pos));
            playerTimeAll.setText(format(dur));
            boolean fav = song.id != 0 && new FavoritesStore(this).isFav(song.id);
            playerFav.setImageBitmap(LiteIcons.icon(fav ? LiteIcons.HEART : LiteIcons.HEART_OUTLINE,
                    fav ? 0xFFFF6B81 : 0x88FFFFFF, dp(20)));
            playerQueueCount.setText("队列 " + service.getQueue().size());
            updateLyricForSong(song);
            if (lyricView != null) lyricView.setPosition(pos);
            if (playerLyric != null) {
                String line = currentLyricLine(pos);
                if (line.length() > 0) playerLyric.setText(line);
                else if (lyricLines != null && !lyricLines.isEmpty()) playerLyric.setText("♪");
                else if (lyricLines != null) playerLyric.setText("暂无歌词");
            }
            if (playerCover.getTag() == null || !String.valueOf(playerCover.getTag()).startsWith(
                    song.picUrl == null ? "" : song.picUrl)) {
                playerCover.setTag(song.picUrl == null ? "" : song.picUrl);
                LiteArt.load(playerCover, song.picUrl, playerCover.getWidth() > 0
                        ? playerCover.getWidth() : dp(car() ? 250 : 230), dp(18));
            }
        }
    }

    private void refreshMini() {
        if (service == null || service.getCurrent() == null) {
            if (mini != null) mini.setVisibility(View.GONE);
            if (miniHost != null) miniHost.setVisibility(View.GONE);
        } else {
            refreshState();
        }
    }

    @Override
    public void onPlayerState() {
        runOnUiThread(new Runnable() {
            public void run() { refreshState(); }
        });
    }

    // ---------------- Queue ----------------

    private void showQueue() {
        if (queueOpen) { closeQueue(); return; }
        if (service == null) return;
        final List<Song> queue = service.getQueue();
        if (queue.isEmpty()) { toast("队列是空的"); return; }
        queueOpen = true;
        final FrameLayout wrap = new FrameLayout(this);
        wrap.setBackgroundColor(0x99000000);
        wrap.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { closeQueue(); }
        });
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(14), dp(14), dp(14));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xF21A2129, 0xF20B1016});
        bg.setCornerRadius(0);
        panel.setBackground(bg);
        panel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { }
        });
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                Math.min((int) (getResources().getDisplayMetrics().widthPixels * 0.88f), dp(390)),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.RIGHT);
        wrap.addView(panel, plp);
        LinearLayout head = LiteKit.row(this);
        head.addView(LiteKit.bold(this, "播放队列", 16, LiteKit.TEXT),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView close = LiteKit.icon(this, LiteIcons.CLOSE, LiteKit.TEXT, 18);
        close.setPadding(dp(7), dp(7), dp(7), dp(7));
        LiteKit.press(close);
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { closeQueue(); }
        });
        head.addView(close, new LinearLayout.LayoutParams(dp(32), dp(32)));
        panel.addView(head);
        ScrollView sv = scrollPage();
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(8), 0, dp(20));
        sv.addView(list, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        for (int i = 0; i < queue.size(); i++) {
            final int idx = i;
            Song s = queue.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), dp(9), dp(6), dp(9));
            if (i == service.getIndex()) row.setBackground(LiteKit.round(0x1AD8FF57, dp(10)));
            TextView num = LiteKit.text(this, String.valueOf(i + 1), 9.5f,
                    i == service.getIndex() ? LiteKit.ACCENT : LiteKit.WEAK);
            row.addView(num, new LinearLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            TextView t = LiteKit.bold(this, safe(s.name), 12.5f,
                    i == service.getIndex() ? LiteKit.ACCENT : LiteKit.TEXT);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(t);
            info.addView(LiteKit.text(this, safe(s.artist), 10, LiteKit.WEAK));
            row.addView(info, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LiteKit.press(row);
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (service != null) service.playAt(idx);
                    closeQueue();
                }
            });
            list.addView(row);
        }
        overlayLayer.addView(wrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        wrap.setTag("queue");
        wrap.setAlpha(0f);
        wrap.animate().alpha(1f).setDuration(160).start();
    }

    private void closeQueue() {
        if (!queueOpen) return;
        queueOpen = false;
        for (int i = overlayLayer.getChildCount() - 1; i >= 0; i--) {
            View v = overlayLayer.getChildAt(i);
            if ("queue".equals(v.getTag())) overlayLayer.removeViewAt(i);
        }
    }

    @Override
    public void onBackPressed() {
        if (queueOpen) { closeQueue(); return; }
        if (playerOpen) { closePlayer(); return; }
        if (page == PAGE_SETTINGS) { showPage(PAGE_MY); return; }
        if (page == PAGE_MY && openPlaylist != null && openPlaylist.length() > 0) {
            openPlaylist = "";
            showPage(PAGE_MY);
            return;
        }
        if (page != PAGE_HOME) { showPage(PAGE_HOME); return; }
        super.onBackPressed();
    }

}
