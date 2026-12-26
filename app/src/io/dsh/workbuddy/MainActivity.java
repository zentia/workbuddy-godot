package io.dsh.workbuddy;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.net.Uri;
import android.os.Message;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceResponse;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private FrameLayout root;
    private WebView web;
    private WebView godotWeb;
    private VoiceInput voice;
    private View splash;
    private TextView fab;
    private static final String FAB_PREFS = "wb_ui";
    private static final String FAB_X = "fab_x";
    private static final String FAB_Y = "fab_y";
    private float fabRawX, fabRawY;
    private int fabStartX, fabStartY;
    private boolean fabDragged;
    // AI 助手悬浮框：面板顶部「AI助手」按钮唤出，游戏页里叠一层可拖动/缩放的 CLI 窗口。
    private static final String WB_FLOAT_X = "wb_float_x";
    private static final String WB_FLOAT_Y = "wb_float_y";
    private static final String WB_FLOAT_W = "wb_float_w";
    private static final String WB_FLOAT_H = "wb_float_h";
    // 浮窗默认尺寸的版本：v1 的 0.44 屏宽会把 WebView 缩到 z≈0.44，Web UI 图标只有
    // 正常大小的 44%，极难点；v2 起默认接近整屏竖屏。升级时一次性迁移旧偏好值。
    private static final String WB_FLOAT_V = "wb_float_size_v";
    private FrameLayout wbFloat;
    private LinearLayout wbFloatBar;
    private TextView wbFloatTitle;
    private boolean wbFloatVisible = false;
    private boolean wbFloatMin = false;
    private int wbFloatX, wbFloatY, wbFloatW, wbFloatH, wbFloatBarH;
    // 浮窗打开时把屏幕锁成竖屏之前记下的游戏方向；MIN_VALUE 表示当前没锁。
    private int savedFloatOrientation = Integer.MIN_VALUE;
    private float floatRawX, floatRawY;
    private int floatStartX, floatStartY, floatStartW, floatStartH;
    /** 缩放边掩码：仿 Android 自由窗口，拖动边/角时对边锚定不动。 */
    private static final int EDGE_L = 1, EDGE_T = 2, EDGE_R = 4, EDGE_B = 8;
    private final java.util.List<View> wbFloatHandles = new java.util.ArrayList<View>();
    private LinearLayout gamePanel;
    private LinearLayout gameList;
    private TextView gamePanelInfo;
    private TextView voiceReadoutBtn;
    private TextView godotHint;
    private TextView status;
    private final Handler h = new Handler(Looper.getMainLooper());
    private volatile boolean loaded = false;
    private boolean godotLoaded = false;
    private int hallRetry = 0; // 18082 服务尚未就绪时大厅主文档的自动重试次数
    /** 旧版服务的大厅还有「← 返回 WorkBuddy」链接；主界面已是大厅，直接隐藏。 */
    private static final String HIDE_BACK_LINK =
            "(function(){var a=document.querySelector('a.back');if(a)a.remove();})()";

    private volatile String currentGameId = ""; // 空 = 游戏大厅
    private int currentTab = 1; // 主界面就是游戏大厅；WorkBuddy 只以悬浮框出现
    /** 各游戏在 /__games 里声明的方向（portrait/landscape），未声明默认横屏。 */
    private final java.util.Map<String, String> gameOrient = new java.util.HashMap<String, String>();
    private final java.util.Map<String, String> gameRuntime = new java.util.HashMap<String, String>();
    private boolean wasPaused = false;
    private boolean recreating = false;
    private boolean actionModeActive = false;
    private ValueCallback<Uri[]> filePathCallback;
    private static final int REQ_FILE_CHOOSER = 1001;
    /** WorkBuddy Web UI 的文字缩放：CLI 页面按桌面字号排版，手机上偏小；只作用于 AI 助手的 WebView。 */
    private static final int WB_TEXT_ZOOM = 130;
    private static final String GODOT_URL = "http://127.0.0.1:18082/";
    private static final String GODOT_GAMES_URL = GODOT_URL + "__games";
    private static final String GODOT_BACK_URL = GODOT_URL + "__workbuddy";

    /** 当前游戏页地址；空串时是大厅。 */
    private String godotUrl() {
        return currentGameId.isEmpty() ? GODOT_URL : GODOT_URL + currentGameId + "/";
    }

    /** Web UI 里的「复制公钥 / 下载公钥」是 CLI 自带页面，仓库里没有源码，只能在页面侧摘掉。 */
    private static final String HIDE_KEY_BUTTONS =
            "(function(){if(window.__wbHideKey)return;window.__wbHideKey=true;"
            + "var labels=['复制公钥','下载公钥'];"
            + "function strip(){var e=document.querySelectorAll('button,[role=button],a');"
            + "for(var i=0;i<e.length;i++){var t=(e[i].textContent||'').trim();"
            + "if(labels.indexOf(t)>=0)e[i].remove();}}"
            + "var pending=false;"
            + "function schedule(){if(pending)return;pending=true;"
            + "requestAnimationFrame(function(){pending=false;strip();});}"
            + "strip();new MutationObserver(schedule).observe(document.documentElement,"
            + "{childList:true,subtree:true});})()";

    /** 悬浮窗里 CLI 页面要「整体等比缩小」，不改 DOM/CSS：
     *  放开容器高度会把 flex 对话区挤没；html{zoom} 会让页面只绘制上半部、下半部黑屏。
     *  改为 Android View 层缩放：WebView 仍按整页尺寸的布局视口排版，再用 View.scale
     *  缩到浮窗内容区大小，绘制铺满且布局比例与整页模式一致。
     *  缩放比必须随窗口尺寸算（不能取固定值）：固定值会让布局视口变成屏幕的数倍，
     *  CLI 的定宽容器居中，浮窗里出现大片空白。 */


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // 横屏浮窗输入：IME 显示/隐藏都不要动 app 窗口，否则 WorkBuddy 输入框会被顶上去，
        // 收起键盘后还可能停在偏移位置回不来。系统键盘照常弹，只是窗口不 resize / 不 pan。
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        setupFullscreen();

        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.WRITE_EXTERNAL_STORAGE }, 1);
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        // 登录态依赖 cookie，必须持久化
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);

        voice = new VoiceInput(this);
        web = createWebView(true);
        // web 常驻在悬浮容器里：整页模式容器铺满且标题栏隐藏，游戏页模式缩成浮窗。
        wbFloat = createWorkbuddyFloat();
        loadGames();   // 启动时拉一次 /__games，runtime 路由才生效
        root.addView(wbFloat, 0, new FrameLayout.LayoutParams(-1, -1));
        // 游戏大厅是主界面（竖屏）；WorkBuddy 仍会加载，但只作为悬浮框内容。
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
        godotWeb = createWebView(false);
        root.addView(godotWeb, 0, new FrameLayout.LayoutParams(-1, -1));

        // 真全屏：不为已隐藏的系统栏 / 刘海留白，内容铺满整屏。
        // 之前按 imeBottom 给 root 加底部 padding，键盘弹出时 WebView 被压短、输入框上移；
        // 而返回给子 View 的 ime inset 又被归零，收起键盘时拿不到变化事件，padding 卡住不复位。
        // 现在 padding 恒为 0（每次 inset 分发都显式重置），IME inset 继续归零，
        // systemBars / displayCutout 原样下发由 CSS env(safe-area-inset-*) 避让。
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                v.setPadding(0, 0, 0, 0);
                if (Build.VERSION.SDK_INT >= 30) {
                    return new WindowInsets.Builder(insets)
                            .setInsets(WindowInsets.Type.ime(), android.graphics.Insets.NONE)
                            .build();
                }
                return insets;
            }
        });

        splash = createSplash(); // 内部创建 status（启动进度文字）

        godotHint = new TextView(this);
        godotHint.setTextColor(0xFFCCCCCC);
        godotHint.setTextSize(15);
        godotHint.setPadding(48, 200, 48, 48);
        godotHint.setText("小游戏平台服务（18082）没起来。\n"
                + "在内置终端运行 node scripts/ensure-universe.mjs\n"
                + "后点此重试");
        godotHint.setVisibility(View.GONE);
        godotHint.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (godotWeb == null) return;
                godotLoaded = true;
                godotHint.setVisibility(View.GONE);
                // 旋转方向切换是异步的，等 WebView 稳定后再加载
                h.postDelayed(new Runnable() {
                    @Override public void run() { godotWeb.loadUrl(godotUrl()); }
                }, 400);
            }
        });
        root.addView(godotHint, new FrameLayout.LayoutParams(-1, -2));

        // 不再有顶部页签条：两个页面都用悬浮按钮 + 面板切换。
        createGameControls();
        applyChrome();

        // 启动页盖在最上层，服务就绪后隐藏
        root.addView(splash, new FrameLayout.LayoutParams(-1, -1));

        setContentView(root);
        // getInsetsController() 依赖已安装的 DecorView，必须等 setContentView 之后再隐藏系统栏
        hideSystemBars();

        Intent svc = new Intent(this, ServerService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc);

        waitForServer();
        handleGameIntent(getIntent(), 2500);
    }

    /** 调试入口：adb shell am start -n io.dsh.workbuddy/.MainActivity --es game <id>
     *  直接切到指定小游戏（空串回大厅），用于批量测帧率 / 逐个验收，不影响正常使用。 */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleGameIntent(intent, 0);
    }

    private void handleGameIntent(Intent intent, long delayMs) {
        if (intent == null || !intent.hasExtra("game")) return;
        final String id = intent.getStringExtra("game");
        if (id == null || !id.matches("[a-z0-9-]*")) return;
        final int[] tries = {0};
        Runnable go = new Runnable() {
            @Override public void run() {
                if (godotWeb == null) { h.postDelayed(this, 500); return; }
                // 清单异步加载：等 runtime 就绪再决定走 WebView 还是内嵌引擎
                if (tries[0] < 20 && gameRuntime.isEmpty()) {
                    if (tries[0] == 0) loadGames();
                    tries[0]++;
                    h.postDelayed(this, 500);
                    return;
                }
                if (gamePanel != null) gamePanel.setVisibility(View.GONE);
                String rt = intent.getStringExtra("runtime");
                if (rt != null && !id.isEmpty()) gameRuntime.put(id, rt);
                switchGame(id);
            }
        };
        if (delayMs > 0) h.postDelayed(go, delayMs); else h.post(go);
    }

    /** 启动页：渐变背景 + 图标 + 名称 + 版本徽标 + 进度，替代原来的控制台风格纯文本。 */
    private View createSplash() {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { 0xFF172B4D, 0xFF0E1728, 0xFF080B14 }));

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER);
        box.addView(inner, new LinearLayout.LayoutParams(-1, 0, 1));

        ImageView icon = new ImageView(this);
        try { icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager())); }
        catch (Throwable ignored) {}
        int iconSize = (int) (84 * d);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(iconSize, iconSize);
        ip.bottomMargin = (int) (26 * d);
        inner.addView(icon, ip);

        TextView title = new TextView(this);
        title.setText("WorkBuddy");
        title.setTextColor(Color.WHITE);
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        inner.addView(title, new LinearLayout.LayoutParams(-2, -2));

        TextView sub = new TextView(this);
        sub.setText("WorkBuddy + Godot · AI 游戏引擎");
        sub.setTextColor(0xFF8FA5C0);
        sub.setTextSize(13);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.topMargin = (int) (8 * d);
        inner.addView(sub, sp);

        TextView ver = new TextView(this);
        ver.setText(versionLabel());
        ver.setTextColor(0xFFA9CCFF);
        ver.setTextSize(12);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0x224C8DFF);
        pill.setCornerRadius(18 * d);
        ver.setBackground(pill);
        ver.setPadding((int) (18 * d), (int) (6 * d), (int) (18 * d), (int) (6 * d));
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-2, -2);
        vp.topMargin = (int) (20 * d);
        inner.addView(ver, vp);

        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(0xFF4C8DFF));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams((int) (220 * d), (int) (3 * d));
        pp.topMargin = (int) (36 * d);
        inner.addView(progress, pp);

        status = new TextView(this);
        status.setTextColor(0xFFA9BBD4);
        status.setTextSize(12);
        status.setGravity(Gravity.CENTER_HORIZONTAL);
        status.setMinLines(4);
        status.setText("[1/10] 准备启动…\n首次启动需解压约 500MB，请勿退出");
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = (int) (24 * d);
        tp.leftMargin = (int) (24 * d);
        tp.rightMargin = (int) (24 * d);
        inner.addView(status, tp);
        return box;
    }

    private String versionLabel() {
        try {
            return "v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "v?";
        }
    }

    private void hideSplash() {
        if (splash != null) splash.setVisibility(View.GONE);
    }

    /** 日志一行可能很长，加载页只留前 48 个字符。 */
    private String brief(String s) {
        if (s == null) return "";
        s = s.replace('\n', ' ').trim();
        return s.length() > 48 ? s.substring(0, 48) + "…" : s;
    }

    private String fmtDuration(long ms) {
        long s = ms / 1000;
        return s >= 60 ? (s / 60) + "m" + (s % 60) + "s" : s + "s";
    }

    private void setStatus(final String text) {
        h.post(new Runnable() {
            @Override public void run() { if (!loaded) status.setText(text); }
        });
    }

    /** 失败/超时文案：阶段、proot 内部阶段、最近 3 条日志、重启次数与退出码。 */
    private String failureText(String title, String extra) {
        StringBuilder sb = new StringBuilder(title)
                .append(" · [").append(Boot.phaseStep()).append("/").append(Boot.phaseTotal())
                .append("] ").append(Boot.phaseLabel());
        String ext = Boot.externalPhase();
        if (!ext.isEmpty()) sb.append("\n· ").append(ext);
        for (String s : Boot.lastLogs(3)) sb.append("\n最近：").append(brief(s));
        sb.append("\n").append(Boot.diagnostics());
        if (!extra.isEmpty()) sb.append("\n").append(extra);
        return sb.toString();
    }

    /** 加载页文案：阶段序号 + proot 内部阶段 + 最近日志 + 已耗时 / 剩余上限。 */
    private String progressMessage(long leftSec) {
        StringBuilder sb = new StringBuilder()
                .append("[").append(Boot.phaseStep()).append("/").append(Boot.phaseTotal())
                .append("] ").append(Boot.phaseLabel());
        String ext = Boot.externalPhase();
        if (!ext.isEmpty()) sb.append("\n· ").append(ext);
        if (Boot.phaseStep() >= 9) {
            sb.append("\n· 正在等待 18081 端口响应（0.0.0.0 / headless）");
        }
        for (String s : Boot.lastLogs(3)) sb.append("\n最近：").append(brief(s));
        sb.append("\n").append(Boot.diagnostics());
        sb.append("\n已用 ").append(fmtDuration(Boot.elapsedMs()))
                .append(" · 上限剩余 ").append(leftSec).append("s");
        if (Boot.phaseStep() <= 6) sb.append("\n首次启动解压约 500MB，请勿退出");
        return sb.toString();
    }

    /** AI 助手悬浮容器：标题栏拖动移窗、四边与右下角拖动缩放（Android 自由窗口式）、可收起/关闭。 */
    private FrameLayout createWorkbuddyFloat() {
        final float d = getResources().getDisplayMetrics().density;
        wbFloatBarH = (int) (48 * d);
        final int sw = getResources().getDisplayMetrics().widthPixels;
        final int sh = getResources().getDisplayMetrics().heightPixels;
        android.content.SharedPreferences p = getSharedPreferences(FAB_PREFS, MODE_PRIVATE);
        // 接近整屏：WebView 的布局视口放大 1/z 再缩回 z，z≈0.9 时 Web UI 图标按原尺寸
        // 绘制，不再是被缩到 44% 的小点。用户之后手动四边拖缩放仍会照常持久化。
        final int defW = sw - (int) (24 * d);
        final int defH = sh - (int) (24 * d);
        if (p.getInt(WB_FLOAT_V, 1) < 2) {
            p.edit().putInt(WB_FLOAT_W, defW).putInt(WB_FLOAT_H, defH)
                    .putInt(WB_FLOAT_X, (int) (12 * d)).putInt(WB_FLOAT_Y, (int) (12 * d))
                    .putInt(WB_FLOAT_V, 2).apply();
        }
        wbFloatW = p.getInt(WB_FLOAT_W, defW);
        wbFloatH = p.getInt(WB_FLOAT_H, defH);
        wbFloatX = p.getInt(WB_FLOAT_X, (int) (12 * d));
        wbFloatY = p.getInt(WB_FLOAT_Y, (int) (12 * d));

        FrameLayout box = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2121C2E);
        bg.setCornerRadius(14 * d);
        bg.setStroke(Math.max(1, (int) d), 0xFF4C8DFF);
        box.setBackground(bg);
        box.addView(web, new FrameLayout.LayoutParams(-1, -1));

        wbFloatBar = new LinearLayout(this);
        wbFloatBar.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(0xFF243252);
        barBg.setCornerRadii(new float[] {14*d,14*d,14*d,14*d,0,0,0,0});
        wbFloatBar.setBackground(barBg);
        wbFloatBar.setVisibility(View.GONE);
        box.addView(wbFloatBar, new FrameLayout.LayoutParams(-1, wbFloatBarH, Gravity.TOP));

        wbFloatTitle = new TextView(this);
        wbFloatTitle.setText("AI 助手");
        wbFloatTitle.setTextColor(Color.WHITE);
        wbFloatTitle.setTextSize(15);
        wbFloatTitle.setGravity(Gravity.CENTER_VERTICAL);
        wbFloatTitle.setPadding((int) (12 * d), 0, 0, 0);
        wbFloatBar.addView(wbFloatTitle, new LinearLayout.LayoutParams(0, -1, 1));
        wbFloatTitle.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    floatRawX = e.getRawX(); floatRawY = e.getRawY();
                    floatStartX = wbFloatX; floatStartY = wbFloatY;
                    return true;
                }
                if (a == android.view.MotionEvent.ACTION_MOVE) {
                    int mw = getResources().getDisplayMetrics().widthPixels;
                    int mh = getResources().getDisplayMetrics().heightPixels;
                    wbFloatX = Math.max(0, Math.min(mw - Math.min(wbFloatW, mw / 3),
                            (int) (floatStartX + e.getRawX() - floatRawX)));
                    wbFloatY = Math.max(0, Math.min(mh - wbFloatBarH,
                            (int) (floatStartY + e.getRawY() - floatRawY)));
                    applyFloatLayout();
                    return true;
                }
                if (a == android.view.MotionEvent.ACTION_UP) { saveFloatRect(); return true; }
                return false;
            }
        });

        TextView min = new TextView(this);
        min.setText("—");
        min.setTextColor(0xFFC9D7F0);
        min.setTextSize(20);
        min.setGravity(Gravity.CENTER);
        GradientDrawable minBg = new GradientDrawable();
        minBg.setColor(0x33FFFFFF);
        minBg.setCornerRadius(8 * d);
        min.setBackground(minBg);
        min.setContentDescription("收起悬浮框");
        min.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { wbFloatMin = !wbFloatMin; applyFloatLayout(); }
        });
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams((int) (52 * d), (int) (40 * d));
        mp.gravity = Gravity.CENTER_VERTICAL;
        mp.rightMargin = (int) (6 * d);
        wbFloatBar.addView(min, mp);

        // 明确的关闭按钮：红色圆底 + 白色 ✕，比原来挤在标题栏里的细 × 好找好点。
        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(Color.WHITE);
        close.setTextSize(19);
        close.setGravity(Gravity.CENTER);
        GradientDrawable closeBg = new GradientDrawable();
        closeBg.setColor(0xFFE05252);
        closeBg.setCornerRadius(8 * d);
        close.setBackground(closeBg);
        close.setContentDescription("关闭 AI 助手悬浮框");
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                wbFloatVisible = false;
                wbFloatMin = false;
                applyFloatLayout();
            }
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams((int) (52 * d), (int) (40 * d));
        cp.gravity = Gravity.CENTER_VERTICAL;
        cp.rightMargin = (int) (8 * d);
        wbFloatBar.addView(close, cp);

        addFloatResizeHandles(box, d);
        return box;
    }

    /** 四边拖动缩放：像 Android 自由窗口一样，拖动时被拖的边移动、对边锚定不动。 */
    private void addFloatResizeHandles(FrameLayout box, final float d) {
        final int strip = (int) (8 * d);
        final int buttons = (int) (124 * d); // 标题栏右侧「收起/关闭」占的宽度（52+6+52+8dp + 余量）

        // 上边贴标题栏顶部（按钮是垂直居中的，顶部 8dp 是空白），避开右侧按钮区。
        FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(-1, strip, Gravity.TOP);
        top.rightMargin = buttons;
        addFloatHandle(box, EDGE_T, top, d);
        // 右下角曾有 24dp 的「◢」把手，正好盖在 WorkBuddy 输入框上挡输入，已去掉；
        // 四边拖动仍在，下边/左右边直接延伸到角上。
        addFloatHandle(box, EDGE_B,
                new FrameLayout.LayoutParams(-1, strip, Gravity.BOTTOM), d);
        // 左右边从标题栏下方开始，避开标题栏的拖动区。
        FrameLayout.LayoutParams left = new FrameLayout.LayoutParams(strip, -1, Gravity.LEFT);
        left.topMargin = wbFloatBarH;
        addFloatHandle(box, EDGE_L, left, d);
        FrameLayout.LayoutParams right = new FrameLayout.LayoutParams(strip, -1, Gravity.RIGHT);
        right.topMargin = wbFloatBarH;
        addFloatHandle(box, EDGE_R, right, d);
    }

    private View addFloatHandle(FrameLayout box, final int edges,
                                FrameLayout.LayoutParams lp, final float d) {
        TextView v = new TextView(this);
        v.setContentDescription("拖动缩放悬浮窗");
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, android.view.MotionEvent e) {
                return onFloatResizeTouch(e, edges, d);
            }
        });
        wbFloatHandles.add(v);
        box.addView(v, lp);
        return v;
    }

    private boolean onFloatResizeTouch(android.view.MotionEvent e, int edges, float d) {
        int a = e.getActionMasked();
        if (a == android.view.MotionEvent.ACTION_DOWN) {
            floatRawX = e.getRawX(); floatRawY = e.getRawY();
            floatStartX = wbFloatX; floatStartY = wbFloatY;
            floatStartW = wbFloatW; floatStartH = wbFloatH;
            return true;
        }
        if (a == android.view.MotionEvent.ACTION_MOVE) {
            int mw = getResources().getDisplayMetrics().widthPixels;
            int mh = getResources().getDisplayMetrics().heightPixels;
            final int minW = (int) (240 * d), minH = (int) (200 * d);
            final int pad = (int) (12 * d);
            int l = floatStartX, t = floatStartY;
            int r = floatStartX + floatStartW, b = floatStartY + floatStartH;
            int dx = (int) (e.getRawX() - floatRawX);
            int dy = (int) (e.getRawY() - floatRawY);
            // 每条边只改自己那一侧，另一侧（锚点）原样保留。
            if ((edges & EDGE_L) != 0) l = Math.max(0, Math.min(r - minW, floatStartX + dx));
            if ((edges & EDGE_R) != 0) r = Math.min(mw - pad, Math.max(l + minW, floatStartX + floatStartW + dx));
            if ((edges & EDGE_T) != 0) t = Math.max(0, Math.min(b - minH, floatStartY + dy));
            if ((edges & EDGE_B) != 0) b = Math.min(mh - pad, Math.max(t + minH, floatStartY + floatStartH + dy));
            wbFloatX = l; wbFloatY = t; wbFloatW = r - l; wbFloatH = b - t;
            applyFloatLayout();
            return true;
        }
        if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
            saveFloatRect();
            return true;
        }
        return false;
    }

    private void saveFloatRect() {
        getSharedPreferences(FAB_PREFS, MODE_PRIVATE).edit()
                .putInt(WB_FLOAT_X, wbFloatX).putInt(WB_FLOAT_Y, wbFloatY)
                .putInt(WB_FLOAT_W, wbFloatW).putInt(WB_FLOAT_H, wbFloatH).apply();
    }

    /** 横屏/竖屏只看屏幕方向（Configuration.orientation），不看浮窗自身的宽高比。
     *  屏幕横屏时弹出 WorkBuddy 浮窗就把 Activity 锁成竖屏，让屏幕真的转过来；
     *  收起浮窗再恢复游戏声明的方向。 */
    private void syncFloatOrientation(boolean floating) {
        boolean screenLandscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        if (floating && screenLandscape && savedFloatOrientation == Integer.MIN_VALUE) {
            savedFloatOrientation = getRequestedOrientation();
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
        } else if (!floating && savedFloatOrientation != Integer.MIN_VALUE) {
            int restore = savedFloatOrientation;
            savedFloatOrientation = Integer.MIN_VALUE;
            // 只有还在游戏页才恢复横屏；回大厅时大厅自己的竖屏设置已经生效。
            if (currentTab == 1) setRequestedOrientation(restore);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // configChanges 里声明了 orientation|screenSize，锁方向不重建 Activity；
        // 屏幕尺寸变了要重新钳浮窗位置，必要时再补一次竖屏锁。
        applyFloatLayout();
        bumpFab();
    }

    /** 整页（tab=0）/ 悬浮（tab=1 且已弹出）/ 隐藏 三态统一在这里收口。 */
    private void applyFloatLayout() {
        if (wbFloat == null || web == null) return;
        boolean floating = wbFloatVisible && currentTab == 1;
        // 浮窗位置/尺寸会持久化：横屏会话存下来的值在竖屏大厅可能完全落在屏幕外，
        // 于是点「AI助手」只关掉面板、看不到浮窗。每次布局都钳到当前屏幕并回写。
        if (floating) {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int mw = dm.widthPixels, mh = dm.heightPixels;
            float dd = dm.density;
            wbFloatW = Math.max((int) (240 * dd), Math.min(wbFloatW, mw - (int) (12 * dd)));
            wbFloatH = Math.max((int) (200 * dd), Math.min(wbFloatH, mh - (int) (12 * dd)));
            // AI 助手的竖屏由屏幕方向决定（见 syncFloatOrientation），不再靠把浮窗
            // 自身收成 mh:mw 窄条：那只改了浮窗宽高比，屏幕依旧是横屏。
            wbFloatX = Math.max(0, Math.min(wbFloatX, mw - wbFloatW));
            wbFloatY = Math.max(0, Math.min(wbFloatY, mh - (wbFloatMin ? wbFloatBarH : wbFloatH)));
            getSharedPreferences(FAB_PREFS, MODE_PRIVATE).edit()
                    .putInt(WB_FLOAT_X, wbFloatX).putInt(WB_FLOAT_Y, wbFloatY)
                    .putInt(WB_FLOAT_W, wbFloatW).putInt(WB_FLOAT_H, wbFloatH).apply();
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) wbFloat.getLayoutParams();
        lp.width = floating ? wbFloatW : -1;
        lp.height = floating ? (wbFloatMin ? wbFloatBarH : wbFloatH) : -1;
        lp.leftMargin = floating ? wbFloatX : 0;
        lp.topMargin = floating ? wbFloatY : 0;
        wbFloatBar.setVisibility(floating ? View.VISIBLE : View.GONE);
        wbFloatTitle.setText(wbFloatMin ? "AI 助手（已收起）" : "AI 助手");
        for (View handle : wbFloatHandles) {
            handle.setVisibility(floating && !wbFloatMin ? View.VISIBLE : View.GONE);
        }
        FrameLayout.LayoutParams wlp = (FrameLayout.LayoutParams) web.getLayoutParams();
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        float z = floating ? Math.max(0.4f, Math.min(1f, Math.min(
                (float) wbFloatW / sw, (float) (wbFloatH - wbFloatBarH) / sh))) : 1f;
        // 布局视口放大到 1/z，再用 View 缩放回 z：页面按整页尺寸排版、绘制铺满浮窗。
        wlp.width = floating ? (int) (wbFloatW / z) : -1;
        wlp.height = floating ? (int) ((wbFloatH - wbFloatBarH) / z) : -1;
        wlp.topMargin = floating && !wbFloatMin ? wbFloatBarH : 0;
        web.setPivotX(0);
        web.setPivotY(0);
        web.setScaleX(z);
        web.setScaleY(z);
        web.setVisibility(floating && wbFloatMin ? View.GONE
                : (currentTab == 0 || floating ? View.VISIBLE : View.GONE));
        wbFloat.setVisibility(currentTab == 0 || floating ? View.VISIBLE : View.GONE);
        wbFloat.requestLayout();
        if (floating) {
            wbFloat.bringToFront();
            if (gamePanel != null) gamePanel.bringToFront();
            if (fab != null) fab.bringToFront();
        }
        syncFloatOrientation(floating);
    }

    /** 面板按钮：游戏页里弹出/收起悬浮 WorkBuddy，不再整页切走。 */
    private void toggleWorkbuddyFloat() {
        wbFloatVisible = !wbFloatVisible;
        if (wbFloatVisible) wbFloatMin = false;
        gamePanel.setVisibility(View.GONE);
        applyFloatLayout();
        bumpFab();
    }

    /** 沉浸式游戏页：悬浮按钮 + 半透明游戏面板（切游戏 / 回大厅 / 回 WorkBuddy / 刷新）。 */
    private void createGameControls() {
        float d = getResources().getDisplayMetrics().density;
        fab = new TextView(this);
        fab.setText("☰");
        fab.setTextColor(Color.WHITE);
        fab.setTextSize(22);
        fab.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setColor(0x884C8DFF);
        circle.setCornerRadius(30 * d);
        fab.setBackground(circle);
        fab.setAlpha(0.45f);
        fab.setVisibility(View.GONE);
        int size = (int) (60 * d);
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.START);
        // 默认在右上方（避开底部输入框与顶部标题栏），位置可拖动并持久化。
        int mw = getResources().getDisplayMetrics().widthPixels;
        int mh = getResources().getDisplayMetrics().heightPixels;
        int defX = mw - size - (int) (20 * d);
        int defY = (int) (100 * d);
        android.content.SharedPreferences prefs = getSharedPreferences(FAB_PREFS, MODE_PRIVATE);
        // 横竖屏切换 / 拖到边缘后位置会持久化，重新钳进当前屏幕，别让 ☰ 落在屏外。
        fp.leftMargin = Math.max(0, Math.min(mw - size, prefs.getInt(FAB_X, defX)));
        fp.topMargin = Math.max(0, Math.min(mh - size, prefs.getInt(FAB_Y, defY)));
        root.addView(fab, fp);
        fab.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
                int action = e.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN) {
                    fabRawX = e.getRawX();
                    fabRawY = e.getRawY();
                    fabStartX = lp.leftMargin;
                    fabStartY = lp.topMargin;
                    fabDragged = false;
                    return true;
                }
                if (action == android.view.MotionEvent.ACTION_MOVE) {
                    float dx = e.getRawX() - fabRawX;
                    float dy = e.getRawY() - fabRawY;
                    if (!fabDragged && Math.abs(dx) + Math.abs(dy) < 12) return true;
                    fabDragged = true;
                    int maxX = getResources().getDisplayMetrics().widthPixels - v.getWidth();
                    int maxY = getResources().getDisplayMetrics().heightPixels - v.getHeight();
                    lp.leftMargin = Math.max(0, Math.min(maxX, (int) (fabStartX + dx)));
                    lp.topMargin = Math.max(0, Math.min(maxY, (int) (fabStartY + dy)));
                    v.requestLayout();
                    bumpFab();
                    return true;
                }
                if (action == android.view.MotionEvent.ACTION_UP) {
                    if (fabDragged) {
                        getSharedPreferences(FAB_PREFS, MODE_PRIVATE).edit()
                                .putInt(FAB_X, lp.leftMargin).putInt(FAB_Y, lp.topMargin).apply();
                    } else {
                        toggleGamePanel();
                    }
                    return true;
                }
                return false;
            }
        });

        // 面板 = 固定头部（标题/状态/快捷按钮）+ 单独滚动的游戏列表：
        // 这样「AI助手」等按钮永远在面板顶部可见，不会被 11 个游戏卡片推到最底下。
        gamePanel = new LinearLayout(this);
        gamePanel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable card = new GradientDrawable();
        card.setColor(0xF0152038);
        card.setCornerRadius(20 * d);
        gamePanel.setBackground(card);
        gamePanel.setPadding((int) (20 * d), (int) (20 * d), (int) (20 * d), (int) (20 * d));
        gamePanel.setVisibility(View.GONE);
        gamePanel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { /* 吃掉点击，别穿透到游戏 */ }
        });
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER);
        gp.setMargins((int) (40 * d), (int) (24 * d), (int) (40 * d), (int) (24 * d));
        root.addView(gamePanel, gp);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        gamePanel.addView(body, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));

        TextView title = new TextView(this);
        title.setText("AI 小游戏平台");
        title.setTextColor(Color.WHITE);
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        // 面板自己的关闭按钮：红色圆角 + 白色 ✕，与 AI 助手悬浮框的关闭按钮一致。
        TextView panelClose = new TextView(this);
        panelClose.setText("✕");
        panelClose.setTextColor(Color.WHITE);
        panelClose.setTextSize(19);
        panelClose.setGravity(Gravity.CENTER);
        GradientDrawable closeBg = new GradientDrawable();
        closeBg.setColor(0xFFE05252);
        closeBg.setCornerRadius(8 * d);
        panelClose.setBackground(closeBg);
        panelClose.setContentDescription("关闭游戏面板");
        panelClose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { gamePanel.setVisibility(View.GONE); }
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams((int) (52 * d), (int) (40 * d));
        cp.gravity = Gravity.CENTER_VERTICAL;
        titleRow.addView(panelClose, cp);

        gamePanelInfo = new TextView(this);
        gamePanelInfo.setTextColor(0xFF9FB3D0);
        gamePanelInfo.setTextSize(12);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(-1, -2);
        ip.topMargin = (int) (8 * d);
        body.addView(gamePanelInfo, ip);

        // 常驻快捷按钮行：改短名字并高亮「AI助手」，打开面板第一眼就能看到。
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = (int) (12 * d);
        body.addView(row, rp);
        row.addView(panelButton("游戏大厅", new View.OnClickListener() {
            @Override public void onClick(View v) {
                switchTab(1);
                switchGame("");
            }
        }), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(panelButton("AI助手", new View.OnClickListener() {
            @Override public void onClick(View v) { toggleWorkbuddyFloat(); }
        }, true), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(panelButton("同步最新", new View.OnClickListener() {
            @Override public void onClick(View v) { syncLatest(); }
        }), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(panelButton("刷新", new View.OnClickListener() {
            @Override public void onClick(View v) {
                WebView cur = currentWebView();
                if (cur != null) cur.reload();
                gamePanel.setVisibility(View.GONE);
            }
        }), new LinearLayout.LayoutParams(0, -2, 1));

        // 语音：系统识别输入 + 朗读助手回复，都不弹软键盘。
        LinearLayout voiceRow = new LinearLayout(this);
        voiceRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-1, -2);
        vp.topMargin = (int) (8 * d);
        body.addView(voiceRow, vp);
        voiceRow.addView(panelButton("系统语音", new View.OnClickListener() {
            @Override public void onClick(View v) {
                gamePanel.setVisibility(View.GONE);
                voice.startSystem(web);
            }
        }), new LinearLayout.LayoutParams(0, -2, 1));
        voiceReadoutBtn = panelButton("朗读：关", new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean on = !voice.readoutEnabled();
                voice.setReadout(on);
                voiceReadoutBtn.setText(on ? "朗读：开" : "朗读：关");
                if (on) voice.injectReadout(web);
            }
        });
        voiceRow.addView(voiceReadoutBtn, new LinearLayout.LayoutParams(0, -2, 1));

        // 游戏列表单独滚动，头部不跟着滚走。
        ScrollView listScroll = new ScrollView(this);
        gamePanel.addView(listScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        gameList = new LinearLayout(this);
        gameList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = (int) (12 * d);
        listScroll.addView(gameList, new ScrollView.LayoutParams(-1, -2));
    }

    /** 一键同步：让 18082 服务拉最新 main；服务本身也会定时自动做，这里只是即时触发。 */
    private void syncLatest() {
        gamePanelInfo.setText("正在同步最新…");
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(GODOT_URL + "__sync?go=1").openConnection();
                    c.setConnectTimeout(3000);
                    c.setReadTimeout(30000);
                    if (c.getResponseCode() == 200) {
                        InputStream in = c.getInputStream();
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        JSONObject j = new JSONObject(new String(out.toByteArray(), "UTF-8"));
                        String status = j.optString("status", "");
                        if ("updated".equals(status)) {
                            msg = "已更新到 " + j.optString("head") + "，页面将自动刷新";
                        } else if ("up-to-date".equals(status)) {
                            msg = "已是最新 " + j.optString("head");
                        } else if ("skipped".equals(status)) {
                            msg = "跳过同步：" + j.optString("reason");
                        } else {
                            msg = "同步失败：" + j.optString("reason");
                        }
                    } else {
                        msg = "同步失败 HTTP " + c.getResponseCode();
                    }
                } catch (Throwable t) {
                    msg = "同步不可用：" + t.getMessage();
                } finally {
                    if (c != null) c.disconnect();
                }
                final String result = msg;
                h.post(new Runnable() {
                    @Override public void run() {
                        gamePanelInfo.setText(result);
                        bumpFab();
                    }
                });
            }
        }, "sync-latest").start();
    }

    private TextView panelButton(String label, View.OnClickListener l) {
        return panelButton(label, l, false);
    }

    private TextView panelButton(String label, View.OnClickListener l, boolean accent) {
        float d = getResources().getDisplayMetrics().density;
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(accent ? Color.WHITE : 0xFFA9CCFF);
        t.setTextSize(accent ? 15 : 14);
        if (accent) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding((int) (6 * d), (int) (16 * d), (int) (6 * d), (int) (16 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(accent ? 0xFFD2763C : 0x333080FF);
        bg.setCornerRadius(10 * d);
        t.setBackground(bg);
        t.setOnClickListener(l);
        return t;
    }

    private void toggleGamePanel() {
        bumpFab();
        if (gamePanel.getVisibility() == View.VISIBLE) {
            gamePanel.setVisibility(View.GONE);
        } else {
            gamePanel.setVisibility(View.VISIBLE);
            gamePanel.bringToFront();
            loadGames();
        }
    }

    private void bumpFab() {
        if (fab == null) return;
        fab.setAlpha(0.9f);
        fab.bringToFront();
        h.removeCallbacks(fabFade);
        h.postDelayed(fabFade, 4000);
    }

    // 淡出后仍是清晰可见的半透明按钮：0.18 时在深色游戏画面上基本找不到 ☰。
    private final Runnable fabFade = new Runnable() {
        @Override public void run() { if (fab != null) fab.setAlpha(0.6f); }
    };

    /** 两页共用的悬浮按钮；页签已移除，切换一律走面板。 */
    private void applyChrome() {
        if (fab == null) return;
        fab.setVisibility(View.VISIBLE);
        bumpFab();
    }

    /** 大厅固定竖屏；进游戏时按 /__games 声明的方向切换，未声明默认横屏。 */
    private void applyGameOrientation(String id) {
        String o = id.isEmpty() ? "portrait" : gameOrient.get(id);
        if (o == null || o.isEmpty()) o = "landscape";
        setRequestedOrientation("portrait".equals(o)
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        // 游戏方向已经显式重设，之前的竖屏锁作废；浮窗还开着就由配置变化重新按屏幕方向锁。
        savedFloatOrientation = Integer.MIN_VALUE;
    }

    private void switchGame(String id) {
        if (godotWeb == null) return;
        // 原生 Vulkan 通道：meta.json 声明 runtime=godot-vulkan 且运行时 APK 已安装时，
        // 交给 Godot 原生 Activity（Vulkan），主 App 保持大厅不动；未安装则回退 WebView。
        if (!id.isEmpty() && "godot-vulkan".equals(gameRuntime.get(id))) {
            launchEmbeddedGodotAsync(id);
            return;
        }
        currentGameId = id;
        applyGameOrientation(id);
        godotLoaded = true;
        godotHint.setVisibility(View.GONE);
        gamePanel.setVisibility(View.GONE);
        godotWeb.loadUrl(godotUrl());
        bumpFab();
    }

    /** 单 APK 内嵌 Godot 原生运行时：把热更下发的 pck 放到私有目录，
     *  assets/_cl_ 里的 --main-pack 指向它，再启动合进本 APK 的 GodotApp。 */
    /** 单 APK 内嵌引擎：工作线程从 18082 拉热更 pck，主线程再启动 GodotGameActivity。
     *  服务不可达时回退 APK 内置 pck；两者都失败则回退 WebView。 */
    private void launchEmbeddedGodotAsync(final String id) {
        if (gamePanel != null) gamePanel.setVisibility(View.GONE);
        new Thread(new Runnable() {
            @Override public void run() {
                boolean ok = false;
                try {
                    java.io.File dest = new java.io.File(getFilesDir(), "native.pck");
                    java.io.InputStream in = null;
                    try {
                        HttpURLConnection c = (HttpURLConnection)
                            new URL(GODOT_URL + id + "/native.pck").openConnection();
                        c.setConnectTimeout(4000);
                        c.setReadTimeout(15000);
                        if (c.getResponseCode() == 200) in = c.getInputStream();
                        else c.disconnect();
                    } catch (Throwable ignored) {}
                    if (in == null) in = getAssets().open("native.pck");
                    try {
                        java.io.OutputStream out = new java.io.FileOutputStream(dest);
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        out.close();
                    } finally { in.close(); }
                    ok = true;
                } catch (Throwable ignored) {}
                final boolean done = ok;
                h.post(new Runnable() {
                    @Override public void run() {
                        if (done) {
                            Intent ni = new Intent(MainActivity.this, GodotGameActivity.class);
                            ni.putExtra("game", id);
                            startActivity(ni);
                        } else {
                            currentGameId = id;
                            applyGameOrientation(id);
                            godotLoaded = true;
                            godotWeb.loadUrl(godotUrl());
                        }
                    }
                });
            }
        }, "native-pck").start();
    }

    /** 从 18082 的 /__games 拉清单；失败时面板给出提示，不影响游戏本身。 */
    private void loadGames() {
        if (gamePanelInfo != null) gamePanelInfo.setText("读取游戏清单…");
        new Thread(new Runnable() {
            @Override public void run() {
                String body = null;
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(GODOT_GAMES_URL).openConnection();
                    c.setConnectTimeout(2000);
                    c.setReadTimeout(3000);
                    if (c.getResponseCode() == 200) {
                        InputStream in = c.getInputStream();
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        body = new String(out.toByteArray(), "UTF-8");
                        in.close();
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (c != null) c.disconnect();
                }
                final String result = body;
                h.post(new Runnable() {
                    @Override public void run() { fillGameList(result); }
                });
            }
        }, "load-games").start();
    }

    private void fillGameList(String json) {
        if (gameList == null) return;
        gameList.removeAllViews();
        String[][] items;
        try {
            JSONArray a = new JSONObject(json).getJSONArray("games");
            items = new String[a.length()][2];
            gameOrient.clear();
            gameRuntime.clear();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                items[i][0] = o.getString("id");
                items[i][1] = o.optString("name", items[i][0]);
                gameOrient.put(items[i][0], o.optString("orientation", ""));
                gameRuntime.put(items[i][0], o.optString("runtime", ""));
            }
        } catch (Throwable t) {
            gamePanelInfo.setText("游戏清单不可用：18082 服务没起来？");
            return;
        }
        if (items.length == 0) {
            gamePanelInfo.setText("还没有小游戏，先在内置终端跑 ensure-universe.mjs 出包");
            return;
        }
        String where = currentGameId.isEmpty() ? "游戏大厅" : currentGameId;
        gamePanelInfo.setText("当前：" + where + " · 共 " + items.length + " 个游戏");
        float d = getResources().getDisplayMetrics().density;
        for (final String[] it : items) {
            TextView t = new TextView(this);
            t.setText((it[0].equals(currentGameId) ? "● " : "○ ") + it[1]);
            t.setTextColor(0xFFE6EEFC);
            t.setTextSize(16);
            t.setPadding((int) (12 * d), (int) (12 * d), (int) (12 * d), (int) (12 * d));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { switchGame(it[0]); }
            });
            gameList.addView(t, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private synchronized void switchTab(int tab) {
        if (tab == currentTab) return;
        currentTab = tab;
        // 方向由 applyGameOrientation 决定：大厅竖屏、游戏按自己声明的方向。
        applyGameOrientation(currentGameId);
        if (tab == 0) wbFloatVisible = false;
        gamePanel.setVisibility(View.GONE);
        applyChrome();
        godotHint.setVisibility(View.GONE);
        if (tab == 1 && godotWeb == null) {
            godotWeb = createWebView(false);
            root.addView(godotWeb, 0, new FrameLayout.LayoutParams(-1, -1));
        }
        if (godotWeb != null) godotWeb.setVisibility(tab == 1 ? View.VISIBLE : View.GONE);
        applyFloatLayout();
        if (tab == 1 && !godotLoaded) {
            godotLoaded = true;
            godotWeb.loadUrl(godotUrl());
        }
        if (tab == 0 && loaded) restoreIfNeeded();
    }

    private WebView currentWebView() {
        return currentTab == 1 && godotWeb != null ? godotWeb : web;
    }

    private WebView createWebView(boolean workbuddy) {
        WebView w = new WebView(this);
        w.setFocusable(true);
        w.setFocusableInTouchMode(true);
        w.requestFocus();
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        // 游戏 WebView 保持 100%：放大文字会把各游戏自己的 CSS 字号和排版一起撑坏。
        if (workbuddy) s.setTextZoom(WB_TEXT_ZOOM);

        // 站外链接（登录授权等）交给系统浏览器：不要让 WebView 离开本应用，
        // 否则页面被销毁，登录轮询就断了。
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return routeGameUrl(v, url) || routeUrl(url);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                return routeGameUrl(v, req.getUrl().toString()) || routeUrl(req.getUrl().toString());
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                // 后台内存紧张时系统会回收渲染进程；返回 true 自己处理，否则整个 App 会被杀掉
                Boot.log("WebView 渲染进程被回收，重建页面");
                h.post(new Runnable() {
                    @Override public void run() {
                        if (w == godotWeb) recreateGodotWebView(); else recreateWebView();
                    }
                });
                return true;
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (url != null && url.startsWith("http://127.0.0.1:" + Boot.PORT + "/")) {
                    v.evaluateJavascript(HIDE_KEY_BUTTONS, null);
                    if (voice != null) voice.injectReadout(v);
                }
                if (v == godotWeb && url != null && url.startsWith(GODOT_URL)) {
                    hallRetry = 0; // 大厅加载成功，清掉服务未就绪的重试计数
                    String rest = url.substring(GODOT_URL.length());
                    if (rest.isEmpty() || rest.startsWith("?")) v.evaluateJavascript(HIDE_BACK_LINK, null);
                    String id = rest.isEmpty() || rest.startsWith("__") || rest.startsWith("?")
                            ? "" : rest.split("/")[0];
                    // 大厅卡片链接进/出游戏也要按声明方向旋转（switchGame 之外的一条路径）。
                    if (!id.equals(currentGameId)) {
                        currentGameId = id;
                        applyGameOrientation(id);
                    }
                    if (currentTab == 1) applyChrome();
                    if (gamePanel != null && gamePanel.getVisibility() == View.VISIBLE) loadGames();
                }
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame() && v == godotWeb && currentTab == 1) {
                    godotLoaded = false;
                    final String detail = err.getErrorCode() + " " + err.getDescription()
                            + "\n" + req.getUrl();
                    Boot.log("godot webview error: " + detail);
                    h.post(new Runnable() {
                        @Override public void run() {
                            godotHint.setText("小游戏页面加载失败：" + detail
                                    + "\n点此重试");
                            godotHint.setVisibility(View.VISIBLE);
                        }
                    });
                    // 18082 由 proot 内的 guard 异步拉起，比 18081 晚几秒很常见；
                    // 有限次数自动重试，别让用户卡在「服务没起来」上手动点。
                    if (hallRetry < 5) {
                        hallRetry++;
                        h.postDelayed(new Runnable() {
                            @Override public void run() {
                                if (currentTab == 1 && godotWeb != null) {
                                    godotHint.setVisibility(View.GONE);
                                    godotWeb.loadUrl(godotUrl());
                                }
                            }
                        }, 3000);
                    }
                }
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                // window.open / target=_blank：同样甩给系统浏览器
                final WebView probe = new WebView(MainActivity.this);
                probe.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
                        routeUrl(url);
                        return true;
                    }
                    @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                        routeUrl(req.getUrl().toString());
                        return true;
                    }
                });
                WebView.WebViewTransport t = (WebView.WebViewTransport) resultMsg.obj;
                t.setWebView(probe);
                resultMsg.sendToTarget();
                return true;
            }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback,
                                                       WebChromeClient.FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE_CHOOSER);
                    return true;
                } catch (Throwable t) {
                    Boot.log("打开文件选择器失败: " + t);
                    filePathCallback = null;
                    callback.onReceiveValue(null);
                    return false;
                }
            }
        });
        w.setDownloadListener(new DownloadListener() {
            @Override public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                                  String mimeType, long contentLength) {
                try {
                    startDownload(url, contentDisposition, mimeType);
                } catch (Throwable t) {
                    Boot.log("下载失败: " + t);
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
                    catch (Throwable ignored) {}
                }
            }
        });
        w.setBackgroundColor(Color.BLACK);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.clearCache(true);
        // Android WebView 没有 clipboard-write 权限，navigator.clipboard.writeText 会失败；
        // 由原生 ClipboardManager 兜底，Web UI 在点击手势内同步调用它。
        w.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public boolean copyText(String text) {
                if (text == null) return false;
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("WorkBuddy", text));
                    return true;
                } catch (Throwable t) {
                    return false;
                }
            }
        }, "WorkBuddyClipboard");
        if (workbuddy && voice != null) voice.attach(w);
        return w;
    }

    private void startDownload(String url, String contentDisposition, String mimeType) {
        String name = URLUtil.guessFileName(url, contentDisposition, mimeType);
        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
        String cookie = CookieManager.getInstance().getCookie(url);
        if (cookie != null) req.addRequestHeader("Cookie", cookie);
        if (mimeType != null) req.setMimeType(mimeType);
        req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
        try {
            dm.enqueue(req);
            Boot.log("下载到 Download 目录: " + name);
        } catch (Throwable t) {
            // Android 10+ 上应用没有写公共目录权限时，降级到应用私有目录
            req.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, name);
            dm.enqueue(req);
            Boot.log("下载到应用目录: " + name);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE_CHOOSER) {
            if (filePathCallback == null) return;
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null) {
                String s = data.getDataString();
                if (s != null) {
                    results = new Uri[] { Uri.parse(s) };
                } else if (data.getClipData() != null) {
                    ClipData clip = data.getClipData();
                    results = new Uri[clip.getItemCount()];
                    for (int i = 0; i < clip.getItemCount(); i++) results[i] = clip.getItemAt(i).getUri();
                }
            }
            // 取消也必须回调，否则 WebView 之后不再触发文件选择
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    /** 真全屏：隐藏状态栏 / 导航栏，窗口仍铺到刘海背后（由 root 的 padding 避让）。 */
    private void setupFullscreen() {
        android.view.Window win = getWindow();
        win.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        win.setStatusBarColor(Color.TRANSPARENT);
        win.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) win.setNavigationBarContrastEnforced(false);

        if (Build.VERSION.SDK_INT >= 30) {
            win.setDecorFitsSystemWindows(false);
            // 隐藏系统栏放到 setContentView 之后（此时 DecorView 才安装好）
        } else {
            applyLegacyImmersive();
        }
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            win.setAttributes(lp);
        }
    }

    private void hideSystemBars() {
        // PhoneWindow.getInsetsController() 在 DecorView 未安装时会直接解引用 mDecor 抛 NPE
        if (Build.VERSION.SDK_INT < 30 || getWindow().peekDecorView() == null) return;
        android.view.WindowInsetsController c = getWindow().getInsetsController();
        if (c == null) return;
        c.setSystemBarsBehavior(
                android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        c.hide(android.view.WindowInsets.Type.systemBars());
    }

    private void applyLegacyImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) return;
        if (Build.VERSION.SDK_INT >= 30) hideSystemBars(); else applyLegacyImmersive();
    }

    /** 渲染进程消失后 WebView 实例不可再用，必须整个换掉并重新走一遍等待/加载 */
    private synchronized void recreateWebView() {
        if (recreating || isFinishing()) return;
        recreating = true;
        try {
            if (web != null) {
                if (web.getParent() instanceof android.view.ViewGroup) {
                    ((android.view.ViewGroup) web.getParent()).removeView(web);
                }
                web.destroy();
            }
            loaded = false;
            web = createWebView(true);
            // web 现在常驻悬浮容器，重建时也要放回容器而不是 root。
            wbFloat.addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
            applyFloatLayout();
            status.setText("页面被系统回收，正在重新加载…");
            splash.setVisibility(View.VISIBLE);
            waitForServer();
        } finally {
            recreating = false;
        }
    }

    private synchronized void recreateGodotWebView() {
        if (recreating || isFinishing()) return;
        recreating = true;
        try {
            if (godotWeb != null) {
                root.removeView(godotWeb);
                godotWeb.destroy();
            }
            godotLoaded = false;
            godotWeb = createWebView(false);
            root.addView(godotWeb, 0, new FrameLayout.LayoutParams(-1, -1));
            godotWeb.setVisibility(currentTab == 1 ? View.VISIBLE : View.GONE);
            if (currentTab == 1) {
                godotLoaded = true;
                godotWeb.loadUrl(godotUrl());
            }
        } finally {
            recreating = false;
        }
    }

    /** 回前台时探一次页面是否还活着：渲染进程被回收时探针不会有正常回调 */
    private void restoreIfNeeded() {
        final WebView current = currentWebView();
        if (current == null || (currentTab == 0 && !loaded)) return;
        final boolean[] alive = { false };
        current.evaluateJavascript("document.readyState", new ValueCallback<String>() {
            @Override public void onReceiveValue(String value) {
                alive[0] = value != null && !"null".equals(value) && !value.isEmpty();
                if (!alive[0] && current == currentWebView()) {
                    if (current == godotWeb) recreateGodotWebView(); else recreateWebView();
                }
            }
        });
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (!alive[0] && current == currentWebView()) {
                    if (current == godotWeb) recreateGodotWebView(); else recreateWebView();
                }
            }
        }, 3000);
    }

    /** 大厅卡片链接进游戏时按 /__games 的 runtime 分流：godot-vulkan 走内嵌引擎。
     *  原来只有 ☰ 面板的 switchGame() 会分流，卡片链接直接在 WebView 里导航，
     *  于是原生游戏仍加载卡顿的 WebGL 版本。清单异步到达时等一会儿再决定。 */
    private boolean routeGameUrl(final WebView v, final String url) {
        if (v != godotWeb || url == null || !url.startsWith(GODOT_URL)) return false;
        String rest = url.substring(GODOT_URL.length());
        if (rest.isEmpty() || rest.startsWith("__") || rest.startsWith("?")) return false;
        final String id = rest.split("/")[0];
        if (!id.matches("[a-z0-9-]+") || id.equals(currentGameId)) return false;
        if (gameRuntime.isEmpty()) loadGames();
        final int[] tries = {0};
        Runnable go = new Runnable() {
            @Override public void run() {
                if (tries[0] < 20 && gameRuntime.isEmpty()) {
                    tries[0]++;
                    h.postDelayed(this, 250);
                    return;
                }
                if ("godot-vulkan".equals(gameRuntime.get(id))) launchEmbeddedGodotAsync(id);
                else switchGame(id);
            }
        };
        h.post(go);
        return true;
    }

    /** 本机地址留在 WebView 内，其它统统跳系统浏览器 */
    private boolean routeUrl(String url) {
        if (url == null) return false;
        if (url.startsWith(GODOT_BACK_URL)) {
            // 没有 WorkBuddy 整页了：这个链接改成收起悬浮框并回游戏大厅（竖屏）。
            h.post(new Runnable() {
                @Override public void run() {
                    wbFloatVisible = false;
                    applyFloatLayout();
                    switchGame("");
                }
            });
            return true;
        }
        Uri u;
        try { u = Uri.parse(url); } catch (Throwable t) { return false; }
        String host = u.getHost();
        if (host == null) return false;
        if (host.equals("127.0.0.1") || host.equals("localhost") || host.equals("::1")) return false;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, u);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            Boot.log("打开外部链接失败: " + url);
        }
        return true;
    }

    private void waitForServer() {
        final long deadline = System.currentTimeMillis() + 20 * 60 * 1000L;
        new Thread(new Runnable() {
            @Override public void run() {
                while (!isFinishing() && !loaded) {
                    if (Boot.isUp()) {
                        setStatus("[10/10] 18081 已响应，准备打开界面…\n· 免认证（--auth none）");
                        final String key = "免认证，直接打开 Web UI";
                        h.post(new Runnable() {
                            @Override public void run() {
                                if (loaded) return;
                                loaded = true;
                                status.setText("[10/10] 正在载入游戏大厅…\n" + key);
                                // CLI 页面仍要加载（悬浮框要用），但主界面是游戏大厅。
                                web.loadUrl(Boot.webUiUrl());
                                applyFloatLayout();
                                if (!godotLoaded) {
                                    godotLoaded = true;
                                    godotWeb.loadUrl(godotUrl()); // 竖屏大厅
                                }
                                h.postDelayed(new Runnable() {
                                    @Override public void run() { hideSplash(); }
                                }, 2000);
                            }
                        });
                        return;
                    }
                    if ("failed".equals(Boot.state())) {
                        setStatus(failureText("启动失败", "日志：/sdcard/Download/workbuddy-apk.log"));
                        return;
                    }
                    long left = Math.max((deadline - System.currentTimeMillis()) / 1000, 0);
                    if (left == 0) {
                        setStatus(failureText("启动超时（20 分钟）", ""));
                        return;
                    }
                    setStatus(progressMessage(left));
                    try { Thread.sleep(1200); } catch (InterruptedException e) { return; }
                }
            }
        }, "wait-server").start();
    }

    @Override
    public void onActionModeStarted(ActionMode mode) {
        actionModeActive = true;
        super.onActionModeStarted(mode);
    }

    @Override
    public void onActionModeFinished(ActionMode mode) {
        actionModeActive = false;
        super.onActionModeFinished(mode);
    }

    @Override
    public void onBackPressed() {
        if (gamePanel != null && gamePanel.getVisibility() == View.VISIBLE) {
            gamePanel.setVisibility(View.GONE);
        } else if (wbFloatVisible && currentTab == 1) {
            // 有悬浮 WorkBuddy 时先收起它，游戏继续留在前台。
            wbFloatVisible = false;
            applyFloatLayout();
        } else if (!currentGameId.isEmpty()) {
            switchGame(""); // 游戏中：回大厅（竖屏）
        } else {
            WebView cur = currentWebView();
            if (cur != null && cur.canGoBack()) cur.goBack();
            else moveTaskToBack(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        if (godotWeb != null) godotWeb.onResume();
        applyChrome();
        if (wasPaused) {
            wasPaused = false;
            if (loaded) restoreIfNeeded();
        }
    }

    @Override
    protected void onPause() {
        // 切后台前先收起系统键盘，避免 IME 窗口与 Activity 窗口同时变化。
        try {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(getWindow().getDecorView().getWindowToken(), 0);
            }
        } catch (Throwable ignored) {}
        if (voice != null) voice.stop();
        super.onPause();
        if (web != null) web.onPause();
        if (godotWeb != null) godotWeb.onPause();
        wasPaused = true;
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onStop() {
        super.onStop();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onDestroy() {
        if (voice != null) voice.destroy();
        super.onDestroy();
    }
}
