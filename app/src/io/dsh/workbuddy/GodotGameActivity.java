package io.dsh.workbuddy;

import android.content.ComponentCallbacks2;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.os.Message;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.godotengine.godot.GodotActivity;
import org.godotengine.godot.utils.ProcessPhoenix;

import java.io.File;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 单 APK 内的 Godot 原生运行时入口。
 *  GodotHost.getCommandLine() 会被 Godot.kt 追加到 _cl_ 之后，
 *  这里按当前热更的 pck 指定 --main-pack，实现按游戏切换内容。
 *
 *  GodotActivity 的 godot_app_layout 是纯 FrameLayout，VkSurfaceView 未调用
 *  setZOrderOnTop，所以追加到 android.R.id.content 的普通 View 会画在 Vulkan 画面之上。
 *  WorkBuddy 是 WebView + Android 原生 UI，直接叠在原生游戏上即可，不需要重启进程；
 *  关闭浮窗时 destroy WebView 把内存还回去。只有切换到另一个 godot-vulkan 游戏时，
 *  --main-pack 在引擎启动时就固定了，才走 ProcessPhoenix 重启。 */
public class GodotGameActivity extends GodotActivity {
    private static final String FAB_PREFS = "wb_ui";
    private static final String FAB_X = "fab_x";
    private static final String FAB_Y = "fab_y";
    private static final String WB_FLOAT_X = "wb_float_x";
    private static final String WB_FLOAT_Y = "wb_float_y";
    private static final String WB_FLOAT_W = "wb_float_w";
    private static final String WB_FLOAT_H = "wb_float_h";
    // 与 MainActivity 共用同一份偏好：v1 的 0.44 屏宽让 Web UI 图标缩到 44%，
    // 升级到 v2 的接近整屏竖屏尺寸后不再二次缩放图标。
    private static final String WB_FLOAT_V = "wb_float_size_v";

    private static final int EDGE_L = 1, EDGE_T = 2, EDGE_R = 4, EDGE_B = 8;
    private static final int WB_TEXT_ZOOM = 130;
    private static final String GODOT_URL = "http://127.0.0.1:18082/";

    private float density;
    private TextView fab;
    private View panel;
    private float fabRawX, fabRawY;
    private int fabStartX, fabStartY;
    private boolean fabDragged;

    // WorkBuddy 悬浮窗：与 MainActivity 共用 wb_ui 里的窗口矩形，样式/手势保持一致。
    private FrameLayout wbBox;
    private WebView wbWeb;
    private TextView wbTitle;
    private LinearLayout wbBar;
    private final List<View> wbHandles = new ArrayList<View>();
    private int wbX, wbY, wbW, wbH, wbBarH;
    private boolean wbMin;
    private float dragRawX, dragRawY;
    private int dragStartX, dragStartY, dragStartW, dragStartH;
    // AI 助手打开时把屏幕锁成竖屏之前记下的游戏方向；MIN_VALUE 表示当前没锁。
    private int savedGameOrientation = Integer.MIN_VALUE;

    // 大厅 WebView：同样是叠在 Godot 上的原生 View，回大厅不销毁 Godot 引擎。
    private FrameLayout hallBox;
    private WebView hallWeb;
    private final Set<String> nativeGames = new HashSet<String>();
    private VoiceInput voice;
    private TextView voiceReadoutBtn;
    private ValueCallback<Uri[]> filePathCallback;
    private final Handler h = new Handler(Looper.getMainLooper());
    private static final int REQ_FILE_CHOOSER = 101;

    @Override
    public List<String> getCommandLine() {
        List<String> args = new ArrayList<String>();
        args.add("--main-pack");
        args.add(new java.io.File(getFilesDir(), "native.pck").getAbsolutePath());
        return args;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        installCrashLog();
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        voice = new VoiceInput(this);
        addOverlay();
        // 不管 18081 通不通都要重新确认前台服务：proot 子进程可以成为孤儿继续监听端口，
        // 此时 Boot.isUp() 为真但 ServerService 可能已被回收，进程失去前台保护，
        // 切后台就会被系统连 Godot 引擎一起杀掉。startForegroundService 对已运行服务是幂等的。
        startServiceChain();
        markLifecycle("GodotGameActivity.onCreate");
    }

    @Override
    protected void onPause() {
        markLifecycle("onPause begin");
        // 切后台前先收起系统键盘：IME 窗口和 Activity 窗口同时变化会让 Vulkan surface
        // 在渲染线程还在跑时被销毁，这是最容易触发原生崩溃的时机。
        try {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(getWindow().getDecorView().getWindowToken(), 0);
            }
        } catch (Throwable ignored) {}
        if (voice != null) voice.stop();
        super.onPause();
        if (wbWeb != null) wbWeb.onPause();
        if (hallWeb != null) hallWeb.onPause();
        markLifecycle("onPause done");
    }

    @Override
    protected void onResume() {
        markLifecycle("onResume begin");
        super.onResume();
        if (wbWeb != null) wbWeb.onResume();
        if (hallWeb != null) hallWeb.onResume();
        markLifecycle("onResume done");
    }

    /** 横屏/竖屏只看屏幕方向（Configuration.orientation），不看浮窗自身的宽高比。
     *  屏幕横屏时点开 AI 助手就把整个 Activity 锁成竖屏，让屏幕真的转过来；
     *  关闭助手再恢复原来的游戏方向。savedGameOrientation 同时避免旋转后的配置变化
     *  把刚锁上的方向又解掉。 */
    private void syncAssistantOrientation(boolean assistantOpen) {
        boolean screenLandscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        if (assistantOpen && screenLandscape && savedGameOrientation == Integer.MIN_VALUE) {
            savedGameOrientation = getRequestedOrientation();
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
        } else if (!assistantOpen && savedGameOrientation != Integer.MIN_VALUE) {
            int restore = savedGameOrientation;
            savedGameOrientation = Integer.MIN_VALUE;
            setRequestedOrientation(restore);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // configChanges 里声明了 orientation|screenSize，锁方向不会重建 Activity，
        // 但屏幕尺寸变了，浮窗/☰/面板要按新的屏幕尺寸重新钳位；
        // 助手已经开着时用户手动转到横屏，也要在这里补上竖屏锁。
        syncAssistantOrientation(wbBox != null);
        applyWorkbuddyLayout();
        int mw = getResources().getDisplayMetrics().widthPixels;
        int mh = getResources().getDisplayMetrics().heightPixels;
        if (fab != null) {
            FrameLayout.LayoutParams fp = (FrameLayout.LayoutParams) fab.getLayoutParams();
            fp.leftMargin = Math.max(0, Math.min(mw - fab.getWidth(), fp.leftMargin));
            fp.topMargin = Math.max(0, Math.min(mh - fab.getHeight(), fp.topMargin));
            fab.requestLayout();
        }
        if (panel != null) {
            FrameLayout.LayoutParams pp = (FrameLayout.LayoutParams) panel.getLayoutParams();
            pp.height = (int) Math.min(340 * density, mh * 0.8f);
            panel.requestLayout();
        }
    }

    @Override
    protected void onStop() {
        markLifecycle("onStop begin");
        super.onStop();
        // 不在这一帧 destroy WebView：切后台时 Android 正在销毁 VkSurfaceView 的 surface，
        // 同一帧再释放一个硬件加速的 WebView surface 容易和 Godot 渲染线程撞上原生崩溃。
        // 让浮窗留着，回来还能接着用；真正内存吃紧时由 onTrimMemory 释放。
        markLifecycle("onStop done");
    }

    @Override
    public void onTrimMemory(int level) {
        markLifecycle("onTrimMemory " + level);
        super.onTrimMemory(level);
        // 只在系统真的开始回收内存时释放叠加的 WebView：UI_HIDDEN 就是切后台那一刻，
        // 那时 destroy 等于回到原来的同帧竞争。BACKGROUND 及以上 / RUNNING_CRITICAL
        // 才是内存吃紧，此时释放能避免连 Godot 引擎进程一起被回收。
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            closeWorkbuddy();
            closeHall();
        }
    }

    @Override
    public void onLowMemory() {
        markLifecycle("onLowMemory");
        super.onLowMemory();
        closeWorkbuddy();
        closeHall();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        markLifecycle("onSaveInstanceState");
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        markLifecycle("onDestroy begin");
        closeWorkbuddy();
        closeHall();
        if (voice != null) voice.destroy();
        markLifecycle("onDestroy before super");
        super.onDestroy();
        markLifecycle("onDestroy done");
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_FILE_CHOOSER && filePathCallback != null) {
            Uri[] picked = null;
            if (res == RESULT_OK && data != null && data.getDataString() != null) {
                picked = new Uri[] { Uri.parse(data.getDataString()) };
            }
            filePathCallback.onReceiveValue(picked);
            filePathCallback = null;
            return;
        }
        super.onActivityResult(req, res, data);
    }

    /** 这台设备拿不到 logcat，把原生层的 Java 崩溃栈落到「下载」目录便于排查。 */
    private void installCrashLog() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try {
                    java.io.PrintWriter w = new java.io.PrintWriter(
                            new java.io.FileOutputStream(
                                    new java.io.File("/sdcard/Download", "workbuddy-native-crash.log"), true), true);
                    w.println(new java.util.Date().toString() + " thread=" + t.getName());
                    e.printStackTrace(w);
                    w.close();
                } catch (Throwable ignored) {}
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    /** 设备拿不到 logcat，把生命周期进度落到「下载」目录，便于定位后台原生崩溃卡在哪一步。 */
    private void markLifecycle(String tag) {
        try {
            java.io.PrintWriter w = new java.io.PrintWriter(new java.io.FileOutputStream(
                    new java.io.File("/sdcard/Download", "workbuddy-lifecycle.log"), true), true);
            w.println(new java.util.Date().toString() + " " + tag);
            w.close();
        } catch (Throwable ignored) {}
    }

    private FrameLayout content() {
        return (FrameLayout) findViewById(android.R.id.content);
    }

    /** 层级：大厅 < WorkBuddy 浮窗 < 面板 < ☰，保证 ☰ 永远能点到。 */
    private void raiseChrome() {
        if (hallBox != null) hallBox.bringToFront();
        if (wbBox != null) wbBox.bringToFront();
        if (panel != null) panel.bringToFront();
        if (fab != null) fab.bringToFront();
    }

    // ---------------------------------------------------------------- ☰ 与快捷面板

    private void addOverlay() {
        final float d = density;
        FrameLayout content = content();
        final int size = (int) (60 * d);
        int mw = getResources().getDisplayMetrics().widthPixels;
        int mh = getResources().getDisplayMetrics().heightPixels;

        fab = new TextView(this);
        fab.setText("☰");
        fab.setTextColor(Color.WHITE);
        fab.setTextSize(22);
        fab.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setColor(0x884C8DFF);
        circle.setCornerRadius(30 * d);
        fab.setBackground(circle);
        fab.setAlpha(0.6f);
        int defX = mw - size - (int) (20 * d);
        int defY = (int) (100 * d);
        android.content.SharedPreferences prefs = getSharedPreferences(FAB_PREFS, MODE_PRIVATE);
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.START);
        fp.leftMargin = Math.max(0, Math.min(mw - size, prefs.getInt(FAB_X, defX)));
        fp.topMargin = Math.max(0, Math.min(mh - size, prefs.getInt(FAB_Y, defY)));
        content.addView(fab, fp);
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
                    return true;
                }
                if (action == android.view.MotionEvent.ACTION_UP) {
                    if (fabDragged) {
                        getSharedPreferences(FAB_PREFS, MODE_PRIVATE).edit()
                                .putInt(FAB_X, lp.leftMargin).putInt(FAB_Y, lp.topMargin).apply();
                    } else {
                        togglePanel();
                    }
                    return true;
                }
                return false;
            }
        });

        panel = buildPanel();
        // 按钮变多后给面板一个有界高度，内部滚动，横屏也不会顶出屏幕。
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(
                (int) (240 * d),
                (int) Math.min(400 * d, getResources().getDisplayMetrics().heightPixels * 0.85f),
                Gravity.TOP | Gravity.START);
        content.addView(panel, pp);
        panel.setVisibility(View.GONE);
        raiseChrome();
        loadNativeGames();
    }

    private View buildPanel() {
        float d = density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable card = new GradientDrawable();
        card.setColor(0xF0152038);
        card.setCornerRadius(18 * d);
        box.setBackground(card);
        int pad = (int) (14 * d);
        box.setPadding(pad, pad, pad, pad);

        String id = getIntent().getStringExtra("game");
        TextView title = new TextView(this);
        title.setText("Godot 原生" + (id == null || id.isEmpty() ? "" : " · " + id));
        title.setTextColor(Color.WHITE);
        title.setTextSize(14);
        box.addView(title);

        box.addView(panelButton("AI助手", new Runnable() {
            @Override public void run() { toggleWorkbuddy(); }
        }));
        box.addView(panelButton("系统语音输入", new Runnable() {
            @Override public void run() {
                if (wbWeb == null) {
                    panel.setVisibility(View.GONE);
                    toggleWorkbuddy();
                    toast("AI 助手加载后再点语音");
                    return;
                }
                panel.setVisibility(View.GONE);
                voice.startSystem(wbWeb);
            }
        }));
        voiceReadoutBtn = panelButton("朗读回复：关", new Runnable() {
            @Override public void run() {
                boolean on = !voice.readoutEnabled();
                voice.setReadout(on);
                voiceReadoutBtn.setText(on ? "朗读回复：开" : "朗读回复：关");
                if (on) voice.injectReadout(wbWeb);
            }
        });
        box.addView(voiceReadoutBtn);
        box.addView(panelButton("游戏大厅 / 换游戏", new Runnable() {
            @Override public void run() { toggleHall(); }
        }));
        box.addView(panelButton("截屏（存到下载目录）", new Runnable() {
            @Override public void run() {
                panel.setVisibility(View.GONE);
                // 等面板收起、布局稳定后再抓，否则面板会盖在截图上
                h.postDelayed(new Runnable() {
                    @Override public void run() { captureScreen(); }
                }, 250);
            }
        }));
        box.addView(panelButton("退出游戏（切后台）", new Runnable() {
            @Override public void run() { moveTaskToBack(true); }
        }));
        ScrollView sc = new ScrollView(this);
        sc.addView(box, new ScrollView.LayoutParams(-1, -2));
        return sc;
    }

    // ---------------------------------------------------------------- 截屏

    /** Godot AAR 把 VkSurfaceView 放在 godot_app_layout 里，需要递归找。 */
    private SurfaceView findSurfaceView(View v) {
        if (v instanceof SurfaceView) return (SurfaceView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                SurfaceView s = findSurfaceView(g.getChildAt(i));
                if (s != null) return s;
            }
        }
        return null;
    }

    /** 游戏层用 PixelCopy 读 Vulkan SurfaceView，普通 View 层再叠上去。
     *  SurfaceView 是"打洞"，直接 View.draw() 只会得到黑块，所以必须分两层合成。 */
    private void captureScreen() {
        FrameLayout root = content();
        int w = root.getWidth(), hgt = root.getHeight();
        if (w <= 0 || hgt <= 0) { toast("截屏失败：窗口尺寸未就绪"); return; }
        final SurfaceView game = findSurfaceView(root);
        final Bitmap bmp = Bitmap.createBitmap(w, hgt, Bitmap.Config.ARGB_8888);
        if (game == null || game.getHolder() == null || !game.getHolder().getSurface().isValid()) {
            toast("抓不到游戏层，只截 UI 层");
            saveShot(overlayUi(bmp));
            return;
        }
        try {
            PixelCopy.request(game, bmp, new PixelCopy.OnPixelCopyFinishedListener() {
                @Override public void onPixelCopyFinished(int result) {
                    if (result != PixelCopy.SUCCESS) {
                        toast("游戏层读取失败 code=" + result + "，只截 UI 层");
                        saveShot(overlayUi(bmp));
                    } else {
                        saveShot(overlayUi(bmp));
                    }
                }
            }, h);
        } catch (Throwable t) {
            Boot.log("截屏失败: " + t);
            toast("截屏失败，只截 UI 层");
            saveShot(overlayUi(bmp));
        }
    }

    /** content().draw() 只在普通 View 真正绘制的地方留下非透明像素，正好当叠层。 */
    private Bitmap overlayUi(Bitmap base) {
        try {
            Bitmap ui = Bitmap.createBitmap(base.getWidth(), base.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas uc = new Canvas(ui);
            content().draw(uc);
            new Canvas(base).drawBitmap(ui, 0, 0, null);
            ui.recycle();
        } catch (Throwable t) { Boot.log("UI 叠层失败: " + t); }
        return base;
    }

    private void saveShot(Bitmap b) {
        try {
            File dir = new File("/sdcard/Download");
            if (!dir.isDirectory() || !dir.canWrite()) dir = getExternalFilesDir(null);
            if (dir == null) { toast("没有可写目录"); return; }
            String name = "game-shot-"
                    + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".png";
            File f = new File(dir, name);
            FileOutputStream out = new FileOutputStream(f);
            boolean ok = b.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.flush();
            out.close();
            Boot.log("截屏: " + f.getAbsolutePath() + " " + f.length() + "B ok=" + ok);
            toast("已保存 " + f.getAbsolutePath());
        } catch (Throwable t) {
            Boot.log("截屏保存失败: " + t);
            toast("截屏保存失败: " + t);
        }
    }

    private void toast(final String msg) {
        h.post(new Runnable() {
            @Override public void run() { Toast.makeText(GodotGameActivity.this, msg, Toast.LENGTH_LONG).show(); }
        });
    }

    private TextView panelButton(String label, final Runnable action) {
        float d = density;
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF2A3A5C);
        bg.setCornerRadius(12 * d);
        t.setBackground(bg);
        int vpad = (int) (14 * d);
        t.setPadding(0, vpad, 0, vpad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = (int) (8 * d);
        t.setLayoutParams(lp);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        return t;
    }

    private void togglePanel() {
        if (panel.getVisibility() == View.VISIBLE) {
            panel.setVisibility(View.GONE);
            return;
        }
        FrameLayout.LayoutParams fp = (FrameLayout.LayoutParams) fab.getLayoutParams();
        FrameLayout.LayoutParams pp = (FrameLayout.LayoutParams) panel.getLayoutParams();
        int mw = getResources().getDisplayMetrics().widthPixels;
        int mh = getResources().getDisplayMetrics().heightPixels;
        pp.leftMargin = Math.max(0, Math.min(mw - pp.width, fp.leftMargin + fab.getWidth() - pp.width));
        pp.topMargin = Math.max(0, Math.min(mh - pp.height,
                fp.topMargin + fab.getHeight() + (int) (8 * density)));
        panel.setLayoutParams(pp);
        panel.setVisibility(View.VISIBLE);
        raiseChrome();
    }

    // ---------------------------------------------------------------- WorkBuddy 浮窗

    /** 点「AI助手」才创建 WebView；再点一次或点 ✕ 就 destroy 掉，把内存还回去。 */
    private void toggleWorkbuddy() {
        if (wbBox != null) { closeWorkbuddy(); return; }
        float d = density;
        int mw = getResources().getDisplayMetrics().widthPixels;
        int mh = getResources().getDisplayMetrics().heightPixels;
        wbBarH = (int) (48 * d);
        android.content.SharedPreferences p = getSharedPreferences(FAB_PREFS, MODE_PRIVATE);
        final int defW = mw - (int) (24 * d);
        final int defH = mh - (int) (24 * d);
        if (p.getInt(WB_FLOAT_V, 1) < 2) {
            p.edit().putInt(WB_FLOAT_W, defW).putInt(WB_FLOAT_H, defH)
                    .putInt(WB_FLOAT_X, (int) (12 * d)).putInt(WB_FLOAT_Y, (int) (12 * d))
                    .putInt(WB_FLOAT_V, 2).apply();
        }
        wbW = p.getInt(WB_FLOAT_W, defW);
        wbH = p.getInt(WB_FLOAT_H, defH);
        wbX = p.getInt(WB_FLOAT_X, (int) (12 * d));
        wbY = p.getInt(WB_FLOAT_Y, (int) (12 * d));

        wbBox = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2121C2E);
        bg.setCornerRadius(14 * d);
        bg.setStroke(Math.max(1, (int) d), 0xFF4C8DFF);
        wbBox.setBackground(bg);

        wbWeb = new WebView(this);
        WebSettings s = wbWeb.getSettings();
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
        s.setTextZoom(WB_TEXT_ZOOM);
        wbWeb.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return routeExternal(url);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                return routeExternal(req.getUrl().toString());
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (voice != null && url != null
                        && url.startsWith("http://127.0.0.1:" + Boot.PORT + "/")) {
                    voice.injectReadout(v);
                }
            }
        });
        if (voice != null) voice.attach(wbWeb);
        wbWeb.setWebChromeClient(chromeClient());
        wbBox.addView(wbWeb, new FrameLayout.LayoutParams(-1, -1));

        wbBar = new LinearLayout(this);
        wbBar.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(0xFF243252);
        barBg.setCornerRadii(new float[] {14*d,14*d,14*d,14*d,0,0,0,0});
        wbBar.setBackground(barBg);
        wbBox.addView(wbBar, new FrameLayout.LayoutParams(-1, wbBarH, Gravity.TOP));

        wbTitle = new TextView(this);
        wbTitle.setText("AI 助手");
        wbTitle.setTextColor(Color.WHITE);
        wbTitle.setTextSize(15);
        wbTitle.setGravity(Gravity.CENTER_VERTICAL);
        wbTitle.setPadding((int) (12 * d), 0, 0, 0);
        wbBar.addView(wbTitle, new LinearLayout.LayoutParams(0, -1, 1));
        wbTitle.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    dragRawX = e.getRawX(); dragRawY = e.getRawY();
                    dragStartX = wbX; dragStartY = wbY;
                    return true;
                }
                if (a == android.view.MotionEvent.ACTION_MOVE) {
                    int sw = getResources().getDisplayMetrics().widthPixels;
                    int sh = getResources().getDisplayMetrics().heightPixels;
                    wbX = Math.max(0, Math.min(sw - Math.min(wbW, sw / 3),
                            (int) (dragStartX + e.getRawX() - dragRawX)));
                    wbY = Math.max(0, Math.min(sh - wbBarH,
                            (int) (dragStartY + e.getRawY() - dragRawY)));
                    applyWorkbuddyLayout();
                    return true;
                }
                if (a == android.view.MotionEvent.ACTION_UP) { saveWbRect(); return true; }
                return false;
            }
        });
        wbBar.addView(barButton("—", 0x33FFFFFF, new Runnable() {
            @Override public void run() { wbMin = !wbMin; applyWorkbuddyLayout(); }
        }), buttonParams(d));
        wbBar.addView(barButton("✕", 0xFFE05252, new Runnable() {
            @Override public void run() { closeWorkbuddy(); }
        }), buttonParams(d));

        addResizeHandles(wbBox, d);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(wbW, wbH, Gravity.TOP | Gravity.START);
        lp.leftMargin = wbX;
        lp.topMargin = wbY;
        content().addView(wbBox, lp);
        applyWorkbuddyLayout();
        syncAssistantOrientation(true);
        raiseChrome();
        // 为省性能 proot 可能已被回收；用户主动点开 AI 助手时再拉起，等 18081 就绪才加载。
        // Boot.isUp() 是 HTTP 探活，必须在工作线程轮询，别卡主线程 / 触发 NetworkOnMainThread。
        loadWorkbuddy();
    }

    /** 服务没起来时给一个可点的重试页，而不是让 WebView 停在连接失败的白屏。 */
    private static String serviceRetryHtml(int port) {
        String url = "http://127.0.0.1:" + port + "/";
        return "<html><body style=\"background:#121C2E;color:#C9D7F0;font:15px sans-serif;"
                + "padding:32px;text-align:center\">"
                + "<p>服务（" + port + "）还没起来。</p>"
                + "<p style=\"font-size:12px;color:#8FA5C0\">首次拉起 proot 需要解压并启动 CLI，请稍等。</p>"
                + "<p><a style=\"color:#4C8DFF\" href=\"" + url + "\">点此重试</a></p>"
                + "</body></html>";
    }

    private static boolean portUp(int port) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/").openConnection();
            c.setConnectTimeout(1500);
            c.setReadTimeout(1500);
            int code = c.getResponseCode();
            return code >= 200 && code < 400;
        } catch (Throwable t) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** 走前台服务拉起 proot：GodotGameActivity 自身不常驻服务，
     *  只在这里临时 Boot.start 会在切后台/内存紧张时被立刻回收。 */
    private void startServiceChain() {
        try {
            Intent svc = new Intent(getApplicationContext(), ServerService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc);
        } catch (Throwable t) {
            Boot.start(getApplicationContext());
        }
    }

    /** 冷启动链含 git.tgz 解压 + Web UI 补丁 + git pull(最多60s) + CLI 启动，
     *  原来的 30×700ms≈21s 太短，服务没起来就 loadUrl 会显示「服务没起来」。 */
    private void loadWhenUp(final WebView target, final String url, final int port) {
        // 每次开浮窗都重新确认前台服务；重复 startForegroundService 是幂等的。
        // 只看 Boot.isUp() 不够：孤儿 proot 进程仍监听 18081 时服务可能已经被回收。
        startServiceChain();
        new Thread(new Runnable() {
            @Override public void run() {
                boolean up = false;
                for (int i = 0; i < 180; i++) {
                    if (portUp(port)) { up = true; break; }
                    try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                }
                final boolean ok = up;
                h.post(new Runnable() {
                    @Override public void run() {
                        // 等待期间用户可能关掉浮窗并再开一个：别往已销毁的 WebView 里加载
                        if (target != wbWeb && target != hallWeb) return;
                        if (ok) target.loadUrl(url);
                        else target.loadDataWithBaseURL(url, serviceRetryHtml(port),
                                "text/html", "utf-8", null);
                    }
                });
            }
        }, "wb-service-ready").start();
    }

    private void loadWorkbuddy() {
        loadWhenUp(wbWeb, Boot.webUiUrl(), Boot.PORT);
    }

    private LinearLayout.LayoutParams buttonParams(float d) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams((int) (52 * d), (int) (40 * d));
        p.gravity = Gravity.CENTER_VERTICAL;
        p.rightMargin = (int) (6 * d);
        return p;
    }

    private TextView barButton(String text, int color, final Runnable action) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(text.equals("✕") ? Color.WHITE : 0xFFC9D7F0);
        t.setTextSize(19);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(8 * density);
        t.setBackground(bg);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        return t;
    }

    private void addResizeHandles(FrameLayout box, float d) {
        final int strip = (int) (8 * d);
        final int buttons = (int) (124 * d);
        FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(-1, strip, Gravity.TOP);
        top.rightMargin = buttons;
        addResizeHandle(box, EDGE_T, top);
        // 右下角曾有 24dp 的「◢」把手，正好盖在 WorkBuddy 输入框上挡输入，已去掉；
        // 四边拖动仍在，下边/左右边直接延伸到角上。
        addResizeHandle(box, EDGE_B,
                new FrameLayout.LayoutParams(-1, strip, Gravity.BOTTOM));
        FrameLayout.LayoutParams left = new FrameLayout.LayoutParams(strip, -1, Gravity.LEFT);
        left.topMargin = wbBarH;
        addResizeHandle(box, EDGE_L, left);
        FrameLayout.LayoutParams right = new FrameLayout.LayoutParams(strip, -1, Gravity.RIGHT);
        right.topMargin = wbBarH;
        addResizeHandle(box, EDGE_R, right);
    }

    private void addResizeHandle(FrameLayout box, final int edges, FrameLayout.LayoutParams lp) {
        TextView v = new TextView(this);
        box.addView(v, lp);
        wbHandles.add(v);
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, android.view.MotionEvent e) {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    dragRawX = e.getRawX(); dragRawY = e.getRawY();
                    dragStartX = wbX; dragStartY = wbY;
                    dragStartW = wbW; dragStartH = wbH;
                    return true;
                }
                if (a == android.view.MotionEvent.ACTION_MOVE) {
                    int mw = getResources().getDisplayMetrics().widthPixels;
                    int mh = getResources().getDisplayMetrics().heightPixels;
                    final int minW = (int) (240 * density), minH = (int) (200 * density);
                    final int pad = (int) (12 * density);
                    int l = dragStartX, t = dragStartY;
                    int r = dragStartX + dragStartW, b = dragStartY + dragStartH;
                    int dx = (int) (e.getRawX() - dragRawX);
                    int dy = (int) (e.getRawY() - dragRawY);
                    if ((edges & EDGE_L) != 0) l = Math.max(0, Math.min(r - minW, dragStartX + dx));
                    if ((edges & EDGE_R) != 0) r = Math.min(mw - pad, Math.max(l + minW, dragStartX + dragStartW + dx));
                    if ((edges & EDGE_T) != 0) t = Math.max(0, Math.min(b - minH, dragStartY + dy));
                    if ((edges & EDGE_B) != 0) b = Math.min(mh - pad, Math.max(t + minH, dragStartY + dragStartH + dy));
                    wbX = l; wbY = t; wbW = r - l; wbH = b - t;
                    applyWorkbuddyLayout();
                    return true;
                }
                if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
                    saveWbRect();
                    return true;
                }
                return false;
            }
        });
    }

    private void saveWbRect() {
        getSharedPreferences(FAB_PREFS, MODE_PRIVATE).edit()
                .putInt(WB_FLOAT_X, wbX).putInt(WB_FLOAT_Y, wbY)
                .putInt(WB_FLOAT_W, wbW).putInt(WB_FLOAT_H, wbH).apply();
    }

    /** 与 MainActivity 的 applyFloatLayout 同一套：布局视口放大 1/z，再 View 缩放回 z。 */
    private void applyWorkbuddyLayout() {
        if (wbBox == null || wbWeb == null) return;
        float d = density;
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        wbW = Math.max((int) (240 * d), Math.min(wbW, sw - (int) (12 * d)));
        wbH = Math.max((int) (200 * d), Math.min(wbH, sh - (int) (12 * d)));
        // AI 助手的竖屏由屏幕方向决定（见 syncAssistantOrientation），不再靠把浮窗
        // 自身收成 sh:sw 窄条：那只改了浮窗宽高比，屏幕依旧是横屏。
        wbX = Math.max(0, Math.min(wbX, sw - wbW));
        wbY = Math.max(0, Math.min(wbY, sh - (wbMin ? wbBarH : wbH)));

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) wbBox.getLayoutParams();
        lp.width = wbW;
        lp.height = wbMin ? wbBarH : wbH;
        lp.leftMargin = wbX;
        lp.topMargin = wbY;
        wbBox.requestLayout();
        wbTitle.setText(wbMin ? "AI 助手（已收起）" : "AI 助手");
        for (View handle : wbHandles) handle.setVisibility(wbMin ? View.GONE : View.VISIBLE);

        float z = Math.max(0.4f, Math.min(1f, Math.min((float) wbW / sw, (float) (wbH - wbBarH) / sh)));
        FrameLayout.LayoutParams wlp = (FrameLayout.LayoutParams) wbWeb.getLayoutParams();
        wlp.width = (int) (wbW / z);
        wlp.height = (int) ((wbH - wbBarH) / z);
        wlp.topMargin = wbMin ? 0 : wbBarH;
        wbWeb.setPivotX(0);
        wbWeb.setPivotY(0);
        wbWeb.setScaleX(z);
        wbWeb.setScaleY(z);
        wbWeb.setVisibility(wbMin ? View.GONE : View.VISIBLE);
    }

    /** 关闭时真正释放：从视图树摘掉、stopLoading、destroy，引用置空交给 GC。 */
    private void closeWorkbuddy() {
        if (wbBox == null) return;
        ViewGroup parent = (ViewGroup) wbBox.getParent();
        if (parent != null) parent.removeView(wbBox);
        if (wbWeb != null) {
            wbWeb.stopLoading();
            wbWeb.destroy();
            wbWeb = null;
        }
        wbBox = null;
        wbBar = null;
        wbTitle = null;
        wbHandles.clear();
        wbMin = false;
        syncAssistantOrientation(false);
        raiseChrome();
    }

    // ---------------------------------------------------------------- 大厅 / 换游戏

    private void toggleHall() {
        if (hallBox != null) { closeHall(); return; }
        float d = density;
        hallBox = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF20B1222);
        hallBox.setBackground(bg);

        hallWeb = new WebView(this);
        WebSettings s = hallWeb.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        hallWeb.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return routeHallUrl(url);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                return routeHallUrl(req.getUrl().toString());
            }
        });
        hallWeb.setWebChromeClient(chromeClient());
        int barH = (int) (48 * d);
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(-1, -1);
        wlp.topMargin = barH;
        hallBox.addView(hallWeb, wlp);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(0xFF243252);
        hallBox.addView(bar, new FrameLayout.LayoutParams(-1, barH, Gravity.TOP));
        TextView title = new TextView(this);
        title.setText("游戏大厅（叠在原生游戏上）");
        title.setTextColor(Color.WHITE);
        title.setTextSize(14);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding((int) (12 * d), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        TextView close = barButton("✕", 0xFFE05252, new Runnable() {
            @Override public void run() { closeHall(); }
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams((int) (52 * d), (int) (40 * d));
        cp.gravity = Gravity.CENTER_VERTICAL;
        cp.rightMargin = (int) (8 * d);
        bar.addView(close, cp);

        content().addView(hallBox, new FrameLayout.LayoutParams(-1, -1));
        loadNativeGames();
        // 大厅走 18082：proot 被回收时同样先拉起服务再加载，避免「服务没起来」白屏。
        loadWhenUp(hallWeb, GODOT_URL, 18082);
        raiseChrome();
    }

    private void closeHall() {
        if (hallBox == null) return;
        ViewGroup parent = (ViewGroup) hallBox.getParent();
        if (parent != null) parent.removeView(hallBox);
        if (hallWeb != null) {
            hallWeb.stopLoading();
            hallWeb.destroy();
            hallWeb = null;
        }
        hallBox = null;
        raiseChrome();
    }

    /** 卡片链接：Web 游戏直接在大厅 WebView 里开；godot-vulkan 必须换 --main-pack，
     *  这是唯一需要重启引擎的场景；其余外部链接交系统浏览器。 */
    private boolean routeHallUrl(String url) {
        if (url == null) return false;
        if (url.startsWith(GODOT_URL)) {
            String rest = url.substring(GODOT_URL.length());
            if (!rest.isEmpty() && !rest.startsWith("__") && !rest.startsWith("?")) {
                final String id = rest.split("/")[0];
                if (id.matches("[a-z0-9-]+") && nativeGames.contains(id)) {
                    Intent i = new Intent(this, MainActivity.class);
                    i.putExtra("game", id);
                    i.putExtra("runtime", "godot-vulkan");
                    ProcessPhoenix.triggerRebirth(this, i);
                    return true;
                }
            }
            return false;
        }
        return routeExternal(url);
    }

    private void loadNativeGames() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                            new java.net.URL(GODOT_URL + "__games").openConnection();
                    c.setConnectTimeout(2000);
                    c.setReadTimeout(3000);
                    java.io.InputStream in = c.getInputStream();
                    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    in.close();
                    c.disconnect();
                    org.json.JSONArray a = new org.json.JSONObject(
                            new String(out.toByteArray(), "UTF-8")).getJSONArray("games");
                    final Set<String> found = new HashSet<String>();
                    for (int i = 0; i < a.length(); i++) {
                        org.json.JSONObject o = a.getJSONObject(i);
                        if ("godot-vulkan".equals(o.optString("runtime", ""))) {
                            found.add(o.getString("id"));
                        }
                    }
                    runOnUiThread(new Runnable() {
                        @Override public void run() { nativeGames.clear(); nativeGames.addAll(found); }
                    });
                } catch (Throwable ignored) {}
            }
        }, "native-games").start();
    }

    /** window.open / 选文件：与 MainActivity 的 createWebView 保持一致。 */
    private WebChromeClient chromeClient() {
        return new WebChromeClient() {
            @Override public boolean onCreateWindow(WebView view, boolean isDialog,
                                                   boolean isUserGesture, Message resultMsg) {
                final WebView probe = new WebView(GodotGameActivity.this);
                probe.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
                        routeExternal(url);
                        return true;
                    }
                    @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                        routeExternal(req.getUrl().toString());
                        return true;
                    }
                });
                WebView.WebViewTransport t = (WebView.WebViewTransport) resultMsg.obj;
                t.setWebView(probe);
                resultMsg.sendToTarget();
                return true;
            }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb,
                                                       FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE_CHOOSER);
                    return true;
                } catch (Throwable t) {
                    filePathCallback = null;
                    cb.onReceiveValue(null);
                    return false;
                }
            }
        };
    }

    /** 站外链接（登录授权等）交给系统浏览器，别让 WebView 离开本应用。 */
    private boolean routeExternal(String url) {
        if (url == null) return false;
        Uri u;
        try { u = Uri.parse(url); } catch (Throwable t) { return false; }
        String host = u.getHost();
        if (host == null) return false;
        if (host.equals("127.0.0.1") || host.equals("localhost") || host.equals("::1")) return false;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            Toast.makeText(this, "打开外部链接失败", Toast.LENGTH_SHORT).show();
        }
        return true;
    }
}
