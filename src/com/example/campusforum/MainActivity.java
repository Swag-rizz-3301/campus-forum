package com.example.campusforum;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/**
 * 校园论坛原生版 v18（第一阶段）
 * 全部原生 View，无 WebView。打开先渲染本地 SQLite 缓存/示例数据，后台刷新接口已抽象。
 * 后端：当前未接入云后端；ForumApi 为网络层抽象，
 * 当前 LocalForumApi 用本地库跑通全流程。接云后端时只需新增 RemoteForumApi 实现同一接口。
 */
public class MainActivity extends Activity {
    static final int BG = 0xFFF2F6F2, CARD = 0xFFFFFFFF, INK = 0xFF17251E, SUB = 0xFF7C8B81;
    static final int GREEN = 0xFF2E9E6B, LIGHT = 0xFFE3F2E8, RED = 0xFFE5484D;
    static final String[] BOARDS = {"二手交易", "寻物启事", "失物招领", "互助求助"};
    static final int[][] BOARD_GRAD = {{0xFF3E977B,0xFF5DB696},{0xFFD97657,0xFFE28C6D},{0xFFDD9934,0xFFE8B356},{0xFF6A7ED6,0xFF8294E1}};
    static final String[] KINDS = {"帖子", "二手交易", "寻物启事", "失物招领", "互助求助"};

    Db db; SharedPreferences prefs;
    FrameLayout root; LinearLayout content; LinearLayout navBar; boolean keyboardUp = false; boolean refreshing = false;
    int tab = 0; String boardFilter = null; String query = ""; boolean followingOnly = false;
    String postsQuery = ""; String messagesQuery = ""; // v99 帖子页/消息页各自的搜索词，切页回来保留
    String messagesSection = ""; // v105 消息页四分区：新的关注/评论/点赞/收藏，空=好友会话列表
    final Deque<View> overlays = new ArrayDeque<>();
    // 层叠返回保留底下页面：tab 页缓存不销毁（滚动/分段/展开状态都在），
    // 只有数据变了的 tab 才标记 dirty，返回时重建并恢复原滚动位置。
    final java.util.Map<Integer,View> tabViews = new java.util.HashMap<>();
    final java.util.Set<Integer> dirtyTabs = new java.util.HashSet<>();
    java.util.List<int[]> pendingScrolls = null; // 重建详情/主页时恢复滚动位置
    View activeEmojiPanel = null;
    View activePlusPanel = null;
    String pendingChatPeer = null;
    android.media.MediaPlayer voicePlayer = null;
    IconView playingWave = null; View playingBubble = null; String playingVoicePath = null;
    final android.os.Handler voicePlayHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    Runnable voicePlayTick = null;
    LinearLayout auditFab = null;
    TextView auditBadge = null;
    String[] pendingAvatarPath = null;
    Runnable pendingAvatarRefresh = null;
    java.util.List<String> publishMedia = new ArrayList<>();
    Runnable publishMediaRefresh = null;
    Runnable activeSheetClose = null;
    Runnable activeVideoFullscreenClose = null; // v112 全屏视频返回键先退出全屏并回传进度
    View activeComposerPanel = null;
    View activeComposerPage = null;
    Runnable activeComposerClose = null;
    Runnable keyboardListener = null;
    Runnable keyboardClosingListener = null; // IME 收起动画一开始就回调（点键盘向下箭头）
    boolean suppressComposerKeyboardClose = false;
    int rootMaxH = 0, rootLastH = 0, rootLastW = 0; boolean imeClosingNotified = false;
    // 键盘/表情面板等高同步换位（v66）：imeHiddenPx=键盘当前实际占用高度（adjustResize
    // 窗口变矮量），imeHeightPx=键盘完全升起高度。切换时面板高度=imeHeightPx-imeHiddenPx，
    // 两者之和恒定，输入区位置不动，不再双份占高把输入区顶到顶部、面板与键盘重影。
    int imeHiddenPx = 0, imeHeightPx = 0;
    // v68 根源修复：adjustResize 时窗口 surface 每帧 resize、OnGlobalLayout 又在布局后
    // 才改面板高度，面板永远比键盘慢一帧 -> 同屏重叠重影、输入区跳动割裂。
    // API30+ 改 adjustNothing + decorFitsSystemWindows(false)，窗口不 resize；
    // root 底部 padding 与表情面板高度都由 WindowInsetsAnimation.onProgress 在
    // 布局前同帧驱动，两者之和恒定，键盘顶与面板底严丝合缝。
    int sysTopPx = 0, sysBottomPx = 0, imeInsetPx = 0;
    boolean imeAnimating = false;
    int panelAnimGen = 0;
    View panelSwapPanel = null; int panelSwapTarget = 0;
    boolean panelSwapping = false, panelSwapToEmoji = false;
    android.animation.ValueAnimator panelSwapAnim = null;
    final java.util.Map<View,View> emojiPanelScrolls = new java.util.WeakHashMap<>();
    final java.util.Map<View,View> emojiPanelActions = new java.util.WeakHashMap<>();
    // v91：面板对应的输入框。表情面板打开期间关掉输入框的
    // showSoftInputOnFocus，点输入框只放光标、不再把键盘顶上来与面板叠高。
    final java.util.Map<View,EditText> panelInputTargets = new java.util.WeakHashMap<>();
    // v94 评论键盘彻底重做：不再用 translationY 把展开区沉到键盘后面（真机逐帧
    // 可见打开先只露输入框、工具栏与键盘叠加，关闭键盘落完输入框还残留数帧
    // 才换底栏，就是重影叠加）。改为单一底部容器高度 morph：容器底边恒贴键盘
    // 顶（root padding 驱动），高度=底栏高+高度差*键盘进度，展开区顶对齐、
    // 超出部分被容器裁切，工具栏随容器长高逐帧露出、随收起逐帧裁掉，
    // 全程只有一个物体、零 translation、零溢出绘制。
    View composerOpenView = null; int composerOpenShift = 0, composerOpenTarget = 0;
    int composerMorphBaseH = 0;
    boolean composerOpening = false; boolean composerClosingSync = false;
    View composerMorphWrap = null, composerMorphInner = null, composerMorphBottom = null;
    Runnable composerMorphFinishClose = null;
    android.animation.ValueAnimator composerMorphAnim = null;
    String pendingChatAnimPeer = null;
    // v97 详情页进/退动画：详情页集合（返回时只对详情页做滑出，
    // 程序性 popOverlay 仍同步移除不动画）；重建详情（发评论/语音评论/
    // 编辑保存）置 detailNoSlide，同帧换页不滑入防闪；detailExiting 锁连点。
    final java.util.Set<View> detailPages = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    boolean detailNoSlide = false, detailExiting = false;
    // 私信长按多选（v69）：多选状态跨重建保留，退出/离开聊天清除
    String multiChatPeer = null; View multiChatPage = null;
    final java.util.Set<Long> multiSelected = new java.util.LinkedHashSet<>();
    int chatRestoreScrollY = -1; boolean chatRefreshNoSlide = false;
    Runnable activeComposerVoice = null;
    Runnable activeComposerOpen = null;
    View activeComposerEntry = null;
    View activeComposerBottom = null;
    java.util.List<String> pendingCommentMedia = new ArrayList<>();
    // 通话（本地演示）：全屏页/最小化小窗共用同一计时，返回键最小化不中断
    View callPage = null; View callMini = null; TextView callStatusTv = null; TextView callMiniTv = null;
    String callPeer = null; boolean callVideo = false; boolean callActive = false; long callStart = 0;
    boolean callTransitioning = false; // 最小化/恢复变形动画进行中，锁住连点与返回键防闪烁重叠
    android.animation.ValueAnimator callTransitionAnim = null; // 最小化/恢复单一驱动动画（通话页+小窗同帧）
    View callMorph = null; float callMorphRadiusPx = 0f; GradientDrawable callMorphBg = null; // 最小化/恢复变形容器与其实时圆角（容器坐标，无缩放畸变）
    int callMiniX = -1, callMiniY = -1; int[] callMiniBgColors = null; // v93 小窗底色两端色，morph底色随交叉淡化过渡到它 // 小窗上次位置（吸边后记住）
    android.os.Handler callTimer = null; Runnable callTick = null;
    Runnable pendingCommentMediaRefresh = null;
    ForumApi api;
    final java.util.Map<String,String> avatarPathCache = new java.util.HashMap<>();
    final java.util.Map<String,Bitmap> bitmapCache = new java.util.HashMap<>();
    final java.util.Map<String,int[]> mediaSizeCache = new java.util.HashMap<>();

    interface ForumApi { void refresh(Runnable done); }
    class LocalForumApi implements ForumApi {
        public void refresh(Runnable done) { // 后台刷新占位：本地数据即最新，接云端后在此拉取并写缓存
            new android.os.Handler().postDelayed(done, 60);
        }
    }

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    GradientDrawable round(int color, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(r)); return g; }
    // 细描边：约0.8dp发丝线，不再是1dp粗框；需要粗环时用 roundStrokeW
    GradientDrawable roundStroke(int color, int stroke, int r) { return roundStrokeW(color, stroke, r, 0.8f); }
    GradientDrawable roundStrokeW(int color, int stroke, int r, float wDp) {
        GradientDrawable g = round(color, r);
        g.setStroke(Math.max(1, Math.round(wDp * getResources().getDisplayMetrics().density)), stroke);
        return g;
    }
    GradientDrawable grad(int c1, int c2, int r) { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{c1, c2}); g.setCornerRadius(dp(r)); return g; }
    int pastel(int color) { int r=(color>>16)&255,g=(color>>8)&255,b=color&255; return 0xFF000000|((r+(255-r)*3/4)<<16)|((g+(255-g)*3/4)<<8)|(b+(255-b)*3/4); }

    TextView tv(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD); return t;
    }
    LinearLayout col() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    LinearLayout.LayoutParams lpM(int w, int h, int l, int t, int r, int b) { LinearLayout.LayoutParams p = lp(w, h); p.setMargins(dp(l), dp(t), dp(r), dp(b)); return p; }
    // 复制图标：与 ID 后面同一个图标/尺寸/颜色，点一下直接复制
    FrameLayout copyBox(String label, java.util.function.Supplier<String> value, String doneToast) {
        FrameLayout copyBox = new FrameLayout(this);
        IconView copyIcon = new IconView(this, "copy", SUB);
        copyBox.addView(copyIcon, new FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER));
        copyBox.setLayoutParams(lp(dp(28), dp(24)));
        copyBox.setContentDescription("复制" + label);
        copyBox.setOnClickListener(v -> {
            String text = value.get();
            if (text == null || text.isEmpty()) return;
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
            bounce(copyIcon);
            toast(doneToast);
        });
        return copyBox;
    }
    // ID 行：ID: 号码 + 右边复制图标，点一下复制 ID 到剪贴板
    LinearLayout idLine(String uid) {
        LinearLayout line = row();
        line.addView(tv("ID: " + uid, 13, SUB, false));
        line.addView(copyBox("ID", () -> uid, "ID已复制"));
        return line;
    }
    // 电话行：颜色与 ID 一样（SUB 灰），后面同一个复制图标，点图标直接复制电话
    LinearLayout phoneLine(String phone) {
        LinearLayout line = row();
        TextView t = tv("电话：" + phone, 13, SUB, false);
        t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
        line.addView(t);
        line.addView(copyBox("电话", () -> phone, "电话已复制"));
        return line;
    }
    void bounce(View v) {
        v.animate().cancel();
        v.setScaleX(1.35f); v.setScaleY(1.35f);
        v.animate().scaleX(1f).scaleY(1f).setDuration(260)
            .setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start();
    }

    // 简介气泡：浅绿气泡居中，宽度随文字自适应，太长自动换行、每行居中
    View bioBubble(String bio, int topMargin) {
        LinearLayout wrap = row(); wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView t = tv(bio == null || bio.isEmpty() ? "还没有简介" : bio, 14, 0xFF2F4A3A, false);
        t.setGravity(Gravity.CENTER);
        t.setBackground(roundStroke(0xFFE3F2E8, 0xFFC4E2CF, 18));
        t.setElevation(0); // v90 简介框不要阴影
        t.setPadding(dp(15), dp(8), dp(15), dp(8));
        t.setLineSpacing(dp(2), 1f);
        t.setMaxWidth(Math.max(dp(160), getResources().getDisplayMetrics().widthPixels - dp(72)));
        t.setLayoutParams(lp(-2, -2));
        wrap.addView(t);
        LinearLayout.LayoutParams wp = lp(-1, -2); wp.setMargins(0, dp(topMargin), 0, 0);
        wrap.setLayoutParams(wp);
        return wrap;
    }
    // 聊天气泡底（只私信界面用微信绿）：自己微信绿、对方白色，都带描边+轻阴影
    GradientDrawable chatBubbleBg(boolean mine, int r) {
        GradientDrawable g = roundStroke(mine ? 0xFF95EC69 : 0xFFFFFFFF, mine ? 0xFF79C957 : 0xFFD6D6D6, r);
        return g;
    }
    // 私信语音气泡（v74 按微信）：自己微信绿/对方白色，6dp 小圆角+朝头像的小尾巴，
    // 无描边无投影（旧版描边+1dp 投影一圈毛边）；按下整泡变深（微信式），不缩放。
    // 尾巴占气泡自身宽度一侧 6dp，布局 padding 同步让出，内容不压尾巴。
    class WxVoiceBubbleDrawable extends android.graphics.drawable.Drawable {
        final boolean mine; final boolean tailLeft; final int fill; final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        WxVoiceBubbleDrawable(boolean mine, boolean pressed) { this(mine, pressed, !mine); }
        // v77 颜色与尾巴方向分开：评论区头像都在左边、尾巴都朝左头像
        WxVoiceBubbleDrawable(boolean mine, boolean pressed, boolean tailLeft) {
            this.mine = mine; this.tailLeft = tailLeft;
            fill = mine ? (pressed ? 0xFF7BD94F : 0xFF95EC69) : (pressed ? 0xFFE6E6E6 : 0xFFFFFFFF);
            paint.setColor(fill); paint.setStyle(Paint.Style.FILL);
        }
        @Override public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            float tail = dp(6), r = dp(6);
            float left = b.left + (tailLeft ? tail : 0), right = b.right - (tailLeft ? 0 : tail);
            Path path = new Path();
            path.addRoundRect(new RectF(left, b.top, right, b.bottom), r, r, Path.Direction.CW);
            float ty = b.top + dp(15);
            if (!tailLeft) { path.moveTo(right - 1, ty - dp(5)); path.lineTo(b.right, ty); path.lineTo(right - 1, ty + dp(5)); }
            else { path.moveTo(left + 1, ty - dp(5)); path.lineTo(b.left, ty); path.lineTo(left + 1, ty + dp(5)); }
            path.close();
            c.drawPath(path, paint);
        }
        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
    android.graphics.drawable.StateListDrawable wxVoiceBubbleBg(boolean mine) {
        return wxVoiceBubbleBg(mine, !mine);
    }
    android.graphics.drawable.StateListDrawable wxVoiceBubbleBg(boolean mine, boolean tailLeft) {
        android.graphics.drawable.StateListDrawable sd = new android.graphics.drawable.StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_pressed}, new WxVoiceBubbleDrawable(mine, true, tailLeft));
        sd.addState(new int[]{}, new WxVoiceBubbleDrawable(mine, false, tailLeft));
        return sd;
    }
    // 备注：备注名/电话存本地 prefs，保存后私信与主页显示备注名
    String remarkOf(String name) { return prefs == null ? "" : prefs.getString(acctKey("remark_", name), "").trim(); }
    String phoneOf(String name) {
        String remarkPhone = prefs == null ? "" : prefs.getString(acctKey("phone_", name), "").trim();
        if (!remarkPhone.isEmpty()) return remarkPhone;
        if (db == null || name == null) return "";
        String[] prof = db.profile(name);
        return prof.length > 6 ? prof[6].trim() : "";
    }
    // v103 群聊：peer 用内部键区分群聊与私信，群代码相同就是同一个群。
    // 同一手机四个账号切换后输入同一代码进同一群，消息共用本地表互通（娱乐版）；
    // 不同手机仍需云后端。群聊页按微信：标题群名(人数)、成员昵称、@成员、
    // 群信息成员宫格/群公告/我在群里的昵称/免打扰置顶/清空/退出。
    static final String GROUP_PREFIX = "\u0002GROUP\u0002";
    boolean isGroupPeer(String peer) { return peer != null && peer.startsWith(GROUP_PREFIX); }
    String groupKey(String code) { return GROUP_PREFIX + normalizeGroupCode(code); }
    String groupCodeOf(String peer) { return isGroupPeer(peer) ? peer.substring(GROUP_PREFIX.length()) : ""; }
    String normalizeGroupCode(String code) { return code == null ? "" : code.trim().toUpperCase(java.util.Locale.ROOT); }
    boolean validGroupCode(String code) { return normalizeGroupCode(code).matches("[A-Z0-9_-]{4,20}"); }
    String groupDisplayName(String peer) {
        if (db == null) return "群聊";
        Group g = db.groupByCode(groupCodeOf(peer));
        return g == null || g.name == null || g.name.isEmpty() ? "群聊" : g.name;
    }
    String groupMemberDisplay(String peer, String nick) {
        if (nick == null) return "";
        if (db != null && isGroupPeer(peer)) {
            String alias = db.groupAlias(groupCodeOf(peer), nick);
            if (!alias.isEmpty()) return alias;
        }
        return displayName(nick);
    }
    String displayName(String name) {
        if (isGroupPeer(name)) return groupDisplayName(name);
        if (name == null || name.equals(me())) return name == null ? "" : name;
        String r = remarkOf(name);
        return r.isEmpty() ? name : r;
    }
    // 备注保存后原地刷新已打开页面里标了 tag 的作者名（详情顶栏等），不重建页面
    void updateRemarkNameViews(View v, String name) {
        if (v == null) return;
        if (v instanceof TextView && ("authorNameView:" + name).equals(v.getTag()))
            ((TextView) v).setText(displayName(name));
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) updateRemarkNameViews(g.getChildAt(i), name);
        }
    }
    boolean viewContains(View parent, View child) {
        if (parent == null || child == null) return false;
        if (parent == child) return true;
        if (parent instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) parent;
            for (int i = 0; i < g.getChildCount(); i++) if (viewContains(g.getChildAt(i), child)) return true;
        }
        return false;
    }
    // 弹掉一页前，若焦点在该页输入框里，先清焦点收键盘，避免键盘残留到下一页
    void hideKeyboardIfFocusIn(View page) {
        View f = getCurrentFocus();
        if (f != null && viewContains(page, f)) { f.clearFocus(); hideKeyboard(page); }
    }
    // 性别图标自绘（v70）：系统字体 ♂/♀ 字形墨迹位置不齐、看起来与名字/年龄
    // 不在同一水平线。改自绘图标用 ImageSpan ALIGN_BASELINE 内嵌，图标底边
    // 落在与名字、年龄相同的基线上，高度约等于大写字母高，三者同一水平线。
    class GenderDrawable extends android.graphics.drawable.Drawable {
        final boolean male; final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        GenderDrawable(boolean male, int color) {
            this.male = male;
            p.setColor(color); p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, 1.9f * getResources().getDisplayMetrics().density));
            p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            setBounds(0, 0, dp(14), dp(15));
        }
        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height();
            if (male) {
                c.drawCircle(w * 0.40f, h * 0.62f, w * 0.30f, p);
                c.drawLine(w * 0.60f, h * 0.42f, w * 0.92f, h * 0.10f, p);
                c.drawLine(w * 0.62f, h * 0.10f, w * 0.92f, h * 0.10f, p);
                c.drawLine(w * 0.92f, h * 0.10f, w * 0.92f, h * 0.40f, p);
            } else {
                c.drawCircle(w * 0.50f, h * 0.34f, w * 0.30f, p);
                c.drawLine(w * 0.50f, h * 0.64f, w * 0.50f, h * 0.96f, p);
                c.drawLine(w * 0.28f, h * 0.80f, w * 0.72f, h * 0.80f, p);
            }
        }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { p.setColorFilter(f); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
    // 昵称 + 性别 + 年龄同一行同一基线：单 TextView 分段上色，
    // 昵称右边性别、性别右边年龄，排紧不换行、不上飘
    TextView nameGenderAge(String display, String[] prof) {
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(display);
        b.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, b.length(),
            android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        // 保密在库里存空字符串（也兼容字面「保密」）：不显示性别图标，
        // 年龄用中性灰，不能因为「不是男」就落到女粉（v76 修真机测试截图）
        boolean male = prof != null && prof.length > 0 && "男".equals(prof[0]);
        boolean female = prof != null && prof.length > 0 && "女".equals(prof[0]);
        boolean hasGender = male || female;
        boolean hasAge = prof != null && prof.length > 1 && !prof[1].isEmpty();
        if (hasGender || hasAge) {
            int color = male ? 0xFF3E7CB1 : female ? 0xFFE56B9F : SUB;
            int start = b.length();
            b.append("  ");
            int genderStart = b.length();
            if (hasGender) b.append("\uFFFC"); // 自绘性别图标占位，底边对齐基线
            int genderEnd = b.length();
            if (hasGender && hasAge) b.append(" ");
            int ageStart = b.length();
            if (hasAge) b.append(prof[1]).append("岁");
            b.setSpan(new android.text.style.ForegroundColorSpan(color), start, b.length(),
                android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            // 性别图标做大一点、年龄与性别一样大（v67）：年龄相对字号 1.0
            // （与昵称同大）；性别自绘图标 ALIGN_BASELINE 与名字/年龄同一水平线（v70）
            if (hasGender) b.setSpan(new android.text.style.ImageSpan(
                    new GenderDrawable(male, color), android.text.style.ImageSpan.ALIGN_BASELINE),
                genderStart, genderEnd, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (hasAge) b.setSpan(new android.text.style.RelativeSizeSpan(1.0f), ageStart, b.length(),
                android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, b.length(),
                android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView t = new TextView(this);
        t.setText(b); t.setTextSize(18); t.setTextColor(INK);
        t.setSingleLine(true); t.setEllipsize(null); // 不用省略号
        t.setGravity(Gravity.CENTER_VERTICAL); // 名字/性别/年龄同一水平线
        t.setIncludeFontPadding(true);
        t.setPadding(0, 0, dp(6), 0); // 右边留白，不贴编辑资料胶囊
        t.setLayoutParams(lp(-1, -2));
        fitNameText(t);
        return t;
    }
    // 根源修复（v64）：系统 AutoSize 在 weight 布局里量到的宽度不准，字号没缩够，
    // 「20岁」的「岁」就被右边胶囊削掉。改成布局完成后按真实可用宽度手动量字宽，
    // 放不下就整行等比缩字号（性别/年龄是相对字号跟着缩），保证完整显示不削不省略。
    void fitNameText(TextView t) {
        t.post(() -> {
            int avail = t.getWidth() - t.getPaddingLeft() - t.getPaddingRight();
            if (avail <= 0 || t.getText() == null) return;
            android.text.TextPaint p = new android.text.TextPaint(t.getPaint());
            p.setTextSize(18f * getResources().getDisplayMetrics().scaledDensity);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            float w = android.text.Layout.getDesiredWidth(t.getText(), p); // 计入性别/年龄相对字号
            float sp = w > avail ? Math.max(11f, 18f * avail / w) : 18f;
            if (Math.abs(t.getTextSize() / getResources().getDisplayMetrics().scaledDensity - sp) > 0.1f)
                t.setTextSize(sp);
        });
    }
    // 拉黑弹窗（微信加入黑名单式）：居中白卡、标题+说明、取消/确定左右分
    void showBlacklistDialog(String name, Runnable onDone) {
        boolean blocked = prefs.getBoolean(acctKey("blocked_", name), false);
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(CARD, 12)); softElev(card, 8);
        card.setClipToOutline(true);
        TextView title = tv(blocked ? "移出黑名单" : "加入黑名单", 17, INK, true);
        title.setGravity(Gravity.CENTER); title.setPadding(dp(24), dp(26), dp(24), 0);
        card.addView(title);
        TextView msg = tv(blocked
            ? "移出黑名单后，你将恢复接收对方的消息，并可以继续和对方私信。"
            : "加入黑名单，你将不再收到对方的消息，并且你们相互看不到对方帖子的更新",
            15, 0xFF333333, false);
        msg.setLineSpacing(dp(4), 1f);
        msg.setPadding(dp(28), dp(16), dp(28), dp(24));
        card.addView(msg);
        View div = new View(this); div.setBackgroundColor(0xFFE5E5E5);
        div.setLayoutParams(lp(-1, Math.max(1, dp(1) / 2))); card.addView(div);
        LinearLayout btns = row();
        TextView cancel = tv("取消", 16, 0xFF111111, false);
        cancel.setGravity(Gravity.CENTER); cancel.setPadding(0, dp(15), 0, dp(15));
        LinearLayout.LayoutParams cp = lp(0, -2); cp.weight = 1; cancel.setLayoutParams(cp);
        View vdiv = new View(this); vdiv.setBackgroundColor(0xFFE5E5E5);
        vdiv.setLayoutParams(lp(Math.max(1, dp(1) / 2), -1));
        TextView ok = tv("确定", 16, 0xFF576B95, true);
        ok.setGravity(Gravity.CENTER); ok.setPadding(0, dp(15), 0, dp(15));
        LinearLayout.LayoutParams op = lp(0, -2); op.weight = 1; ok.setLayoutParams(op);
        pressBg(cancel); pressBg(ok);
        btns.addView(cancel); btns.addView(vdiv); btns.addView(ok);
        card.addView(btns);
        int w = Math.min(dp(320), (int) (getResources().getDisplayMetrics().widthPixels * 0.82f));
        dim.addView(card, new FrameLayout.LayoutParams(w, -2, Gravity.CENTER));
        final Runnable[] closer = new Runnable[1];
        closer[0] = () -> {
            if (activeSheetClose == closer[0]) activeSheetClose = null;
            dim.animate().alpha(0f).setDuration(160).start();
            card.animate().alpha(0f).scaleX(0.95f).scaleY(0.95f).setDuration(160)
                .withEndAction(() -> { overlays.remove(dim); root.removeView(dim); updateAuditFab(); }).start();
        };
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        card.setOnClickListener(v -> {});
        cancel.setOnClickListener(v -> closer[0].run());
        ok.setOnClickListener(v -> {
            prefs.edit().putBoolean(acctKey("blocked_", name), !blocked).apply();
            toast(blocked ? "已解除拉黑" : "已拉黑");
            closer[0].run();
            if (onDone != null) new android.os.Handler().postDelayed(onDone, 180);
        });
        pushOverlay(dim);
        dim.setAlpha(0f); card.setAlpha(0f); card.setScaleX(0.92f); card.setScaleY(0.92f);
        dim.animate().alpha(1f).setDuration(200).start();
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
            .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
    }

    // 删除好友弹窗（微信删除联系人式）：底部白 sheet、标题+说明、清空聊天记录勾选、取消/删除
    void showDeleteFriendDialog(String name, Runnable onDeleted) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout sheet = col();
        sheet.setBackground(sheetBg(CARD, 18)); sheet.setClipToOutline(true);
        sheet.setPadding(dp(24), dp(30), dp(24), dp(34));
        TextView title = tv("即将删除联系人\u201c" + displayName(name) + "\u201d", 17, 0xFF111111, true);
        title.setGravity(Gravity.CENTER); sheet.addView(title);
        TextView msg = tv("删除后对方不会收到通知", 14, 0xFF666666, false);
        msg.setGravity(Gravity.CENTER); msg.setPadding(0, dp(14), 0, 0); sheet.addView(msg);
        final boolean[] clearChat = {true};
        LinearLayout checkRow = row(); checkRow.setGravity(Gravity.CENTER);
        checkRow.setPadding(0, dp(34), 0, dp(30));
        FrameLayout checkBox = new FrameLayout(this);
        GradientDrawable cg = new GradientDrawable(); cg.setShape(GradientDrawable.OVAL); cg.setColor(0xFFFA5151);
        checkBox.setBackground(cg);
        IconView tick = new IconView(this, "check", 0xFFFFFFFF);
        checkBox.addView(tick, new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
        checkBox.setLayoutParams(lp(dp(22), dp(22)));
        checkRow.addView(checkBox);
        TextView checkLab = tv("删除联系人同时清空聊天记录", 14, 0xFF888888, false);
        checkLab.setPadding(dp(8), 0, 0, 0); checkRow.addView(checkLab);
        checkRow.setOnClickListener(v -> {
            clearChat[0] = !clearChat[0];
            GradientDrawable ng = new GradientDrawable(); ng.setShape(GradientDrawable.OVAL);
            if (clearChat[0]) ng.setColor(0xFFFA5151);
            else { ng.setColor(0xFFFFFFFF); ng.setStroke(Math.max(1, dp(1)), 0xFFCCCCCC); }
            checkBox.setBackground(ng);
            tick.setVisibility(clearChat[0] ? View.VISIBLE : View.INVISIBLE);
            bounce(checkBox);
        });
        sheet.addView(checkRow);
        LinearLayout btns = row();
        TextView cancel = tv("取消", 16, 0xFF111111, false);
        cancel.setGravity(Gravity.CENTER); cancel.setBackground(round(0xFFF2F2F2, 8));
        cancel.setPadding(0, dp(15), 0, dp(15));
        LinearLayout.LayoutParams cp = lp(0, -2); cp.weight = 1; cp.setMargins(0, 0, dp(8), 0); cancel.setLayoutParams(cp);
        TextView del = tv("删除", 16, 0xFFFFFFFF, false);
        del.setGravity(Gravity.CENTER); del.setBackground(round(0xFFFA5151, 8));
        del.setPadding(0, dp(15), 0, dp(15));
        LinearLayout.LayoutParams dpP = lp(0, -2); dpP.weight = 1; dpP.setMargins(dp(8), 0, 0, 0); del.setLayoutParams(dpP);
        btns.addView(cancel); btns.addView(del); sheet.addView(btns);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        Runnable closer = sheetCloser(dim, sheet);
        activeSheetClose = closer;
        dim.setOnClickListener(v -> closer.run());
        sheet.setOnClickListener(v -> {});
        cancel.setOnClickListener(v -> closer.run());
        del.setOnClickListener(v -> {
            closer.run();
            new android.os.Handler().postDelayed(() -> {
                db.removeFollow(me(), name); db.removeFollow(name, me());
                if (clearChat[0]) {
                    db.clearMessages(me(), name);
                    prefs.edit().putBoolean(acctKey("deleted_chat_", name), true).apply();
                }
                invalidateTabs(1, 3, 4);
                toast("已删除好友");
                if (onDeleted != null) onDeleted.run();
            }, 260);
        });
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }
    // 设置备注（微信式，只有备注名、电话两个功能）
    void showRemarkPage(String name, Runnable onSaved) {
        LinearLayout page = col(); page.setBackgroundColor(0xFFFFFFFF);
        LinearLayout bar = row(); bar.setPadding(dp(18), dp(14), dp(18), dp(4));
        TextView cancel = tv("取消", 16, 0xFF111111, false);
        cancel.setPadding(dp(4), dp(6), dp(16), dp(6));
        bar.addView(cancel);
        View spacer = new View(this);
        LinearLayout.LayoutParams spP = lp(0, 1); spP.weight = 1; spacer.setLayoutParams(spP);
        bar.addView(spacer);
        TextView done = tv("完成", 15, 0xFFB2B2B2, false);
        done.setGravity(Gravity.CENTER);
        done.setBackground(round(0xFFF2F2F2, 8));
        done.setPadding(dp(16), dp(7), dp(16), dp(7));
        bar.addView(done);
        page.addView(bar);
        TextView title = tv("设置备注", 20, 0xFF111111, true);
        title.setGravity(Gravity.CENTER); title.setPadding(0, dp(20), 0, dp(26));
        page.addView(title);
        LinearLayout body = col(); body.setPadding(dp(20), 0, dp(20), dp(24));
        String initRemark = remarkOf(name);
        String initPhone = prefs.getString(acctKey("phone_", name), "");
        body.addView(tv("备注名", 13, 0xFF888888, false));
        EditText remark = new EditText(this);
        remark.setHint(name); remark.setHintTextColor(0xFFB2B2B2);
        remark.setText(initRemark.isEmpty() ? name : initRemark);
        remark.setSelection(remark.getText().length());
        remark.setTextSize(16); remark.setTextColor(0xFF111111); remark.setSingleLine(true);
        remark.setBackground(round(0xFFF5F5F5, 10));
        remark.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams rp = lp(-1, -2); rp.setMargins(0, dp(8), 0, dp(22)); remark.setLayoutParams(rp);
        body.addView(remark);
        body.addView(tv("电话", 13, 0xFF888888, false));
        EditText phone = new EditText(this);
        phone.setHint("添加电话"); phone.setHintTextColor(0xFF576B95);
        phone.setText(initPhone); phone.setTextSize(16); phone.setTextColor(0xFF111111);
        phone.setSingleLine(true);
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        phone.setBackground(round(0xFFF5F5F5, 10));
        phone.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams pp = lp(-1, -2); pp.setMargins(0, dp(8), 0, 0); phone.setLayoutParams(pp);
        // 点进电话输入框「添加电话」提示字就消失，失焦且没填才回来（微信式）
        phone.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) phone.setHint("");
            else if (phone.getText().toString().isEmpty()) phone.setHint("添加电话");
        });
        body.addView(phone);
        page.addView(scroll(body));
        final boolean[] changed = {false};
        Runnable refreshDone = () -> {
            String r = remark.getText().toString().trim();
            String ph = phone.getText().toString().trim();
            String curRemarkShown = initRemark.isEmpty() ? name : initRemark;
            changed[0] = !r.equals(curRemarkShown) || !ph.equals(initPhone);
            done.setTextColor(changed[0] ? 0xFFFFFFFF : 0xFFB2B2B2);
            done.setBackground(round(changed[0] ? 0xFF07C160 : 0xFFF2F2F2, 8));
        };
        TextWatcher watcher = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { refreshDone.run(); }
            public void afterTextChanged(Editable s) {}
        };
        remark.addTextChangedListener(watcher); phone.addTextChangedListener(watcher);
        refreshDone.run();
        // 完成/取消只弹掉备注页本身，底下主页原地保留（滚动位置不动、不露再底下的详情页）；
        // 先清焦点收键盘再弹页，避免键盘残留在主页上闪烁
        Runnable closePage = () -> {
            remark.clearFocus(); phone.clearFocus();
            hideKeyboard(page);
            popOverlay();
        };
        cancel.setOnClickListener(v -> closePage.run());
        done.setOnClickListener(v -> {
            if (!changed[0]) return;
            String r = remark.getText().toString().trim();
            String ph = phone.getText().toString().trim();
            SharedPreferences.Editor ed = prefs.edit();
            if (r.isEmpty() || r.equals(name)) ed.remove(acctKey("remark_", name)); else ed.putString(acctKey("remark_", name), r);
            if (ph.isEmpty()) ed.remove(acctKey("phone_", name)); else ed.putString(acctKey("phone_", name), ph);
            ed.apply();
            toast("已保存");
            invalidateTabs(3, 4);
            updateRemarkNameViews(root, name);
            closePage.run();
            if (onSaved != null) onSaved.run();
        });
        pushOverlay(page);
    }

    interface BoolCallback { void onChange(boolean checked); }

    // iOS 式开关：胶囊轨道变色 + 白色圆钮弹簧滑动（不用安卓原生 Switch）
    View iosSwitch(boolean initial, BoolCallback cb) {
        FrameLayout track = new FrameLayout(this);
        track.setLayoutParams(lp(dp(48), dp(29)));
        final boolean[] on = {initial};
        final int offColor = 0xFFD8DEDA, onColor = 0xFF34C759;
        GradientDrawable bg = round(on[0] ? onColor : offColor, 15);
        track.setBackground(bg);
        View thumb = new View(this);
        GradientDrawable tg = new GradientDrawable(); tg.setShape(GradientDrawable.OVAL); tg.setColor(0xFFFFFFFF);
        thumb.setBackground(tg); thumb.setElevation(dp(1));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(dp(25), dp(25), Gravity.CENTER_VERTICAL | Gravity.LEFT);
        tp.setMargins(dp(2), 0, 0, 0);
        track.addView(thumb, tp);
        thumb.setTranslationX(on[0] ? dp(19) : 0);
        track.setOnClickListener(v -> {
            on[0] = !on[0];
            vibrate();
            thumb.animate().cancel();
            thumb.animate().translationX(on[0] ? dp(19) : 0).setDuration(320)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.6f)).start();
            // 按压缩放一下，像 iOS 开关被捏住（独立动画，不打断圆钮滑动）
            android.animation.ValueAnimator pinch = android.animation.ValueAnimator.ofFloat(1f, 1.18f, 1f);
            pinch.setDuration(300);
            pinch.addUpdateListener(a -> thumb.setScaleX((Float) a.getAnimatedValue()));
            pinch.start();
            android.animation.ValueAnimator colorAnim = android.animation.ValueAnimator.ofObject(
                new android.animation.ArgbEvaluator(), on[0] ? offColor : onColor, on[0] ? onColor : offColor);
            colorAnim.setDuration(260);
            colorAnim.addUpdateListener(a -> bg.setColor((Integer) a.getAnimatedValue()));
            colorAnim.start();
            if (cb != null) cb.onChange(on[0]);
        });
        return track;
    }

    // 高度展开/收起动画（关注粉丝列表原地展开）：先量好目标高度再显示，
    // 高度+上边距一起平滑动画，不先闪一帧全高、不淡入淡出闪烁；连点取消旧动画。
    int measureExpandHeight(View v) {
        int width = 0;
        if (v.getParent() instanceof View) {
            View parent = (View) v.getParent();
            width = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
        }
        if (width <= 0) width = root.getWidth() - dp(32);
        LinearLayout.LayoutParams lpv = (LinearLayout.LayoutParams) v.getLayoutParams();
        width -= lpv.leftMargin + lpv.rightMargin;
        v.measure(View.MeasureSpec.makeMeasureSpec(Math.max(dp(80), width), View.MeasureSpec.EXACTLY),
                  View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return v.getMeasuredHeight();
    }
    void animateExpand(final View v, boolean expand) {
        Object old = v.getTag();
        if (old instanceof android.animation.ValueAnimator) ((android.animation.ValueAnimator) old).cancel();
        v.animate().cancel();
        v.setAlpha(1f); v.setTranslationY(0);
        final LinearLayout.LayoutParams lpv = (LinearLayout.LayoutParams) v.getLayoutParams();
        final int targetMargin = lpv.topMargin > 0 ? lpv.topMargin : dp(10);
        if (expand) {
            final int target = measureExpandHeight(v);
            lpv.height = 0; lpv.topMargin = 0; v.setLayoutParams(lpv);
            v.setVisibility(View.VISIBLE);
            android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(280);
            anim.setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f));
            anim.addUpdateListener(a -> {
                float f = (Float) a.getAnimatedValue();
                LinearLayout.LayoutParams p2 = (LinearLayout.LayoutParams) v.getLayoutParams();
                p2.height = Math.round(target * f);
                p2.topMargin = Math.round(targetMargin * f);
                v.setLayoutParams(p2);
            });
            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                boolean cancelled = false;
                public void onAnimationCancel(android.animation.Animator a) { cancelled = true; }
                public void onAnimationEnd(android.animation.Animator a) {
                    if (cancelled) return;
                    LinearLayout.LayoutParams p2 = (LinearLayout.LayoutParams) v.getLayoutParams();
                    p2.height = LinearLayout.LayoutParams.WRAP_CONTENT; p2.topMargin = targetMargin;
                    v.setLayoutParams(p2);
                }
            });
            v.setTag(anim);
            anim.start();
        } else {
            final int startH = v.getHeight();
            final int startM = lpv.topMargin;
            android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(1f, 0f);
            anim.setDuration(240);
            anim.setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f));
            anim.addUpdateListener(a -> {
                float f = (Float) a.getAnimatedValue();
                LinearLayout.LayoutParams p2 = (LinearLayout.LayoutParams) v.getLayoutParams();
                p2.height = Math.round(startH * f);
                p2.topMargin = Math.round(startM * f);
                v.setLayoutParams(p2);
            });
            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                boolean cancelled = false;
                public void onAnimationCancel(android.animation.Animator a) { cancelled = true; }
                public void onAnimationEnd(android.animation.Animator a) {
                    if (cancelled) return;
                    v.setVisibility(View.GONE);
                    LinearLayout.LayoutParams p2 = (LinearLayout.LayoutParams) v.getLayoutParams();
                    p2.height = LinearLayout.LayoutParams.WRAP_CONTENT; p2.topMargin = targetMargin;
                    v.setLayoutParams(p2);
                }
            });
            v.setTag(anim);
            anim.start();
        }
    }
    // 关注/粉丝互切：内容换掉后高度从旧到新平滑过渡，不整块淡出闪一下
    void swapExpand(final View v, Runnable render) {
        Object old = v.getTag();
        if (old instanceof android.animation.ValueAnimator) ((android.animation.ValueAnimator) old).cancel();
        v.animate().cancel(); v.setAlpha(1f); v.setTranslationY(0);
        final int startH = v.getHeight();
        render.run();
        final int target = measureExpandHeight(v);
        final LinearLayout.LayoutParams lpv = (LinearLayout.LayoutParams) v.getLayoutParams();
        lpv.height = startH; v.setLayoutParams(lpv);
        if (Math.abs(target - startH) < dp(2)) {
            lpv.height = LinearLayout.LayoutParams.WRAP_CONTENT; v.setLayoutParams(lpv); return;
        }
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofInt(startH, target);
        anim.setDuration(260);
        anim.setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f));
        anim.addUpdateListener(a -> {
            LinearLayout.LayoutParams p2 = (LinearLayout.LayoutParams) v.getLayoutParams();
            p2.height = (Integer) a.getAnimatedValue(); v.setLayoutParams(p2);
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            boolean cancelled = false;
            public void onAnimationCancel(android.animation.Animator a) { cancelled = true; }
            public void onAnimationEnd(android.animation.Animator a) {
                if (cancelled) return;
                LinearLayout.LayoutParams p2 = (LinearLayout.LayoutParams) v.getLayoutParams();
                p2.height = LinearLayout.LayoutParams.WRAP_CONTENT; v.setLayoutParams(p2);
            }
        });
        v.setTag(anim);
        anim.start();
    }
    // 底部弹层背景：只有上边两角圆，下边贴屏幕底不悬空
    GradientDrawable sheetBg(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        float rr = dp(r);
        g.setCornerRadii(new float[]{rr, rr, rr, rr, 0, 0, 0, 0});
        return g;
    }
    Bitmap cachedBitmap(String path, int maxPx) {
        if (path == null || path.isEmpty()) return null;
        String key = path + "@" + maxPx;
        Bitmap hit = bitmapCache.get(key);
        if (hit != null && !hit.isRecycled()) return hit;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= maxPx && o.outHeight / (sample * 2) >= maxPx) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap bm = BitmapFactory.decodeFile(path, o2);
            if (bm != null) {
                if (bitmapCache.size() > 40) bitmapCache.clear();
                bitmapCache.put(key, bm);
            }
            return bm;
        } catch (Exception e) { return null; }
    }

    // 视频真实第一帧（发布预览/卡片封面/详情封面都用它）
    // v79 封面模糊错误根源：旧版 getFrameAtTime(0.1秒, OPTION_CLOSEST_SYNC)
    // 取的是最近关键帧不是第一帧，画面对不上；又把帧压到720宽，详情全宽
    // 显示时被放大发糊；旋转元数据没处理，竖拍视频帧方向也错。改取0时刻
    // OPTION_CLOSEST 精确第一帧、ARGB_8888、按旋转元数据转正，只在超
    // 1440宽时等比缩（仍高于详情显示宽，不放大发糊）。
    Bitmap videoFrame(String path) {
        if (path == null || path.isEmpty()) return null;
        String key = "vidframe2:" + path;
        Bitmap hit = bitmapCache.get(key);
        if (hit != null && !hit.isRecycled()) return hit;
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(path);
            Bitmap bm = null;
            if (android.os.Build.VERSION.SDK_INT >= 27) {
                android.media.MediaMetadataRetriever.BitmapParams params =
                    new android.media.MediaMetadataRetriever.BitmapParams();
                params.setPreferredConfig(Bitmap.Config.ARGB_8888);
                bm = r.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST, params);
            }
            if (bm == null) bm = r.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST);
            if (bm == null) bm = r.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_NEXT_SYNC);
            if (bm != null) {
                String rot = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                int deg = 0;
                try { deg = Integer.parseInt(rot); } catch (Exception ignored) {}
                if (deg != 0) {
                    android.graphics.Matrix m = new android.graphics.Matrix();
                    m.postRotate(deg);
                    Bitmap rb = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
                    if (rb != bm) bm = rb;
                }
                if (bm.getWidth() > 1440) {
                    int h = Math.max(1, bm.getHeight() * 1440 / bm.getWidth());
                    bm = Bitmap.createScaledBitmap(bm, 1440, h, true);
                }
                if (bitmapCache.size() > 40) bitmapCache.clear();
                bitmapCache.put(key, bm);
            }
            return bm;
        } catch (Exception e) { return null; }
        finally { try { r.release(); } catch (Exception ignored) {} }
    }
    // 视频原始宽高（考虑旋转），拿不到返回 16:9
    int[] videoSize(String path) {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(path);
            int w = Integer.parseInt(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h = Integer.parseInt(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            String rot = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if ("90".equals(rot) || "270".equals(rot)) { int t = w; w = h; h = t; }
            if (w > 0 && h > 0) return new int[]{w, h};
        } catch (Exception ignored) {}
        finally { try { r.release(); } catch (Exception ignored) {} }
        Bitmap f = videoFrame(path);
        if (f != null && f.getWidth() > 0) return new int[]{f.getWidth(), f.getHeight()};
        return new int[]{16, 9};
    }
    // 视频封面：第一帧铺满，中间小播放钮（发布页不用这个，不带任何覆盖物）
    FrameLayout videoCover(String path, int radius) {
        FrameLayout holder = new FrameLayout(this);
        holder.setBackground(round(0xFFDCE8DC, radius));
        holder.setClipToOutline(true);
        holder.setOutlineProvider(new ViewOutlineProvider() {
            public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(radius)); }
        });
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap f = videoFrame(path);
        if (f != null) iv.setImageBitmap(f);
        holder.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        TextView play = tv("\u25B6", 15, 0xFFFFFFFF, true);
        play.setGravity(Gravity.CENTER);
        GradientDrawable pg = new GradientDrawable(); pg.setShape(GradientDrawable.OVAL); pg.setColor(0x66000000);
        play.setBackground(pg); play.setPadding(dp(3), 0, 0, 0);
        holder.addView(play, new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER));
        return holder;
    }
    // 点封面原地播放（v112）：点画面/左下按钮暂停继续，底部进度条可拖动，
    // 倍速按钮循环切换，右下全屏图标进全屏；全屏退出回传进度/播放状态/倍速。
    void playVideoInline(FrameLayout holder, String path) {
        holder.removeAllViews();
        holder.setBackgroundColor(0xFF000000);
        holder.setOnClickListener(null);
        holder.addView(new VideoBox(path, true), new FrameLayout.LayoutParams(-1, -1));
    }
    String formatVideoTime(int ms) {
        int sec = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60);
    }
    class VideoBox extends FrameLayout {
        final String path;
        final VideoView vv;
        final IconView playIcon, centerIcon, fullIcon;
        final FrameLayout centerBtn;
        final TextView curTime, durTime, speedBtn;
        final SeekBar seek;
        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        final float[] speeds = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};
        android.media.MediaPlayer player = null;
        int speedIndex = 2, duration = 0, pendingSeek = 0;
        View speedMenu = null;
        boolean prepared = false, autoPlay, completed = false, scrubbing = false, fullscreen = false;
        Runnable onExitFullscreen = null;
        final Runnable tick = new Runnable() {
            public void run() {
                if (!isAttachedToWindow()) return;
                updateProgress();
                handler.postDelayed(this, 100);
            }
        };
        VideoBox(String path, boolean autoPlay) {
            super(MainActivity.this);
            this.path = path; this.autoPlay = autoPlay;
            setBackgroundColor(0xFF000000);
            vv = new VideoView(MainActivity.this);
            vv.setVideoPath(path);
            addView(vv, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            // 透明点按层盖住 VideoView：真机点 VideoView 本身暂停不灵，点任意画面都走这里
            View tap = new View(MainActivity.this);
            tap.setClickable(true);
            tap.setOnClickListener(v -> togglePlay());
            addView(tap, new FrameLayout.LayoutParams(-1, -1));
            centerBtn = new FrameLayout(MainActivity.this);
            GradientDrawable cg = new GradientDrawable(); cg.setShape(GradientDrawable.OVAL); cg.setColor(0x66000000);
            centerBtn.setBackground(cg);
            centerIcon = new IconView(MainActivity.this, "pause", 0xFFFFFFFF);
            centerBtn.addView(centerIcon, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
            centerBtn.setVisibility(View.GONE);
            addView(centerBtn, new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER));
            // v113 进度条重做（真机测试截图：半透明灰条盖浅色画面成一大块灰板、
            // 默认轨道几乎看不见、大圆点在最左被裁掉一半、图标过大挤轨道）：
            // 底栏改顶部透明→底部黑的渐变（不再整块灰板），轨道自绘 3dp 圆角
            // （未播半透明白、已播红），圆点缩小到 13dp 并给足左右内边距不裁切，
            // 播放/全屏图标缩小居中、触摸区保留 34dp。
            LinearLayout bar = row();
            bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0x59000000, 0xB3000000}));
            bar.setPadding(dp(6), dp(18), dp(6), dp(4));
            bar.setGravity(Gravity.CENTER_VERTICAL);
            playIcon = new IconView(MainActivity.this, "pause", 0xFFFFFFFF);
            FrameLayout playWrap = new FrameLayout(MainActivity.this);
            playWrap.setClickable(true);
            playWrap.setOnClickListener(v -> togglePlay());
            playWrap.addView(playIcon, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
            bar.addView(playWrap, lp(dp(34), dp(38)));
            curTime = tv("0:00", 11, 0xFFFFFFFF, false); curTime.setGravity(Gravity.CENTER);
            curTime.setShadowLayer(3f, 0, 1f, 0x99000000);
            bar.addView(curTime, lp(dp(34), -2));
            seek = new SeekBar(MainActivity.this);
            seek.setMax(1000); seek.setProgress(0);
            seek.setPadding(dp(9), 0, dp(9), 0);
            seek.setSplitTrack(false);
            seek.setProgressDrawable(videoSeekDrawable());
            seek.setThumb(videoThumbDrawable(dp(14)));
            seek.setThumbOffset(dp(7));
            seek.setOnTouchListener((v, e) -> {
                // 详情轮播会抢横滑：拖进度条时禁止父级拦截，松手恢复
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN && getParent() != null)
                    getParent().requestDisallowInterceptTouchEvent(true);
                else if ((e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL)
                        && getParent() != null)
                    getParent().requestDisallowInterceptTouchEvent(false);
                return false;
            });
            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (fromUser && duration > 0) curTime.setText(formatVideoTime(duration * progress / 1000));
                }
                public void onStartTrackingTouch(SeekBar sb) { scrubbing = true; }
                public void onStopTrackingTouch(SeekBar sb) {
                    scrubbing = false;
                    if (duration > 0) {
                        int pos = duration * sb.getProgress() / 1000;
                        completed = false;
                        vv.seekTo(pos);
                        curTime.setText(formatVideoTime(pos));
                    }
                }
            });
            LinearLayout.LayoutParams seekP = lp(0, dp(38)); seekP.weight = 1; seek.setLayoutParams(seekP);
            bar.addView(seek);
            durTime = tv("0:00", 11, 0xFFFFFFFF, false); durTime.setGravity(Gravity.CENTER);
            durTime.setShadowLayer(3f, 0, 1f, 0x99000000);
            bar.addView(durTime, lp(dp(34), -2));
            speedBtn = tv("1.0x", 12, 0xFFFFFFFF, true);
            speedBtn.setGravity(Gravity.CENTER);
            speedBtn.setShadowLayer(3f, 0, 1f, 0x99000000);
            speedBtn.setPadding(dp(2), dp(10), dp(2), dp(10));
            speedBtn.setOnClickListener(v -> toggleSpeedMenu());
            bar.addView(speedBtn, lp(dp(42), -2));
            fullIcon = new IconView(MainActivity.this, "fullscreen", 0xFFFFFFFF);
            FrameLayout fullWrap = new FrameLayout(MainActivity.this);
            fullWrap.setClickable(true);
            fullWrap.setOnClickListener(v -> { if (fullscreen && onExitFullscreen != null) onExitFullscreen.run(); else openFullscreen(); });
            fullWrap.addView(fullIcon, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
            bar.addView(fullWrap, lp(dp(34), dp(38)));
            addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            vv.setOnPreparedListener(mp -> {
                player = mp; prepared = true;
                duration = Math.max(0, vv.getDuration());
                durTime.setText(formatVideoTime(duration));
                applySpeed(false);
                if (pendingSeek > 0) { vv.seekTo(Math.min(pendingSeek, Math.max(0, duration - 1))); pendingSeek = 0; }
                if (autoPlay) vv.start(); else vv.pause();
                updateIcons(); updateProgress();
            });
            vv.setOnCompletionListener(mp -> {
                completed = true;
                if (duration > 0) { seek.setProgress(1000); curTime.setText(formatVideoTime(duration)); }
                updateIcons();
            });
            vv.setOnErrorListener((mp, what, extra) -> { completed = false; updateIcons(); return true; });
            addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View v) { handler.removeCallbacks(tick); handler.post(tick); }
                public void onViewDetachedFromWindow(View v) { handler.removeCallbacks(tick); }
            });
        }
        android.graphics.drawable.Drawable videoSeekDrawable() {
            GradientDrawable track = new GradientDrawable();
            track.setShape(GradientDrawable.RECTANGLE);
            track.setCornerRadius(dp(2)); track.setColor(0x73FFFFFF);
            GradientDrawable done = new GradientDrawable();
            done.setShape(GradientDrawable.RECTANGLE);
            done.setCornerRadius(dp(2)); done.setColor(RED);
            android.graphics.drawable.ClipDrawable clip = new android.graphics.drawable.ClipDrawable(
                done, Gravity.LEFT, android.graphics.drawable.ClipDrawable.HORIZONTAL);
            android.graphics.drawable.LayerDrawable layers =
                new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{track, clip});
            layers.setId(0, android.R.id.background);
            layers.setId(1, android.R.id.progress);
            layers.setLayerHeight(0, dp(3)); layers.setLayerHeight(1, dp(3));
            layers.setLayerGravity(0, Gravity.CENTER_VERTICAL);
            layers.setLayerGravity(1, Gravity.CENTER_VERTICAL);
            return layers;
        }
        android.graphics.drawable.Drawable videoThumbDrawable(int size) {
            GradientDrawable thumb = new GradientDrawable();
            thumb.setShape(GradientDrawable.OVAL); thumb.setColor(0xFFFFFFFF);
            thumb.setStroke(Math.max(1, dp(1) / 2), 0x33000000);
            thumb.setSize(size, size);
            return thumb;
        }
        String speedLabel(float speed) {
            return speed == Math.round(speed) ? ((int) speed) + ".0x" : speed + "x";
        }
        // v113 倍速自选（测试补充）：点倍速弹出选项菜单自己选，不再只能轮流切换；
        // 菜单贴右下控制条上方，当前倍速绿字+勾，点外面或再点倍速关闭。
        void toggleSpeedMenu() {
            if (speedMenu != null) { closeSpeedMenu(); return; }
            FrameLayout dim = new FrameLayout(MainActivity.this);
            dim.setClickable(true);
            dim.setOnClickListener(v -> closeSpeedMenu());
            LinearLayout card = col();
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xF21C2420); bg.setCornerRadius(dp(14));
            bg.setStroke(Math.max(1, dp(1) / 2), 0x33FFFFFF);
            card.setBackground(bg);
            card.setPadding(dp(6), dp(6), dp(6), dp(6));
            card.setElevation(dp(6));
            TextView title = tv("播放倍速", 12, 0xFFB9C6BE, true);
            title.setPadding(dp(10), dp(6), dp(10), dp(4));
            card.addView(title);
            // 3列x2行紧凑排布：私信里的小视频框也放得下，不会被顶出画面
            for (int r = 0; r < 2; r++) {
                LinearLayout rowLine = row();
                for (int c = 0; c < 3; c++) {
                    final int idx = r * 3 + c;
                    boolean selected = idx == speedIndex;
                    TextView item = tv(speedLabel(speeds[idx]), 14,
                        selected ? 0xFFFFFFFF : 0xFFD7E2DA, selected);
                    item.setGravity(Gravity.CENTER);
                    GradientDrawable pill = new GradientDrawable();
                    pill.setCornerRadius(dp(10));
                    pill.setColor(selected ? GREEN : 0x1FFFFFFF);
                    item.setBackground(pill);
                    item.setOnClickListener(v -> { selectSpeed(idx); closeSpeedMenu(); });
                    LinearLayout.LayoutParams ip = lp(dp(58), dp(38));
                    ip.leftMargin = dp(3); ip.rightMargin = dp(3);
                    ip.topMargin = dp(3); ip.bottomMargin = dp(3);
                    rowLine.addView(item, ip);
                }
                card.addView(rowLine);
            }
            FrameLayout.LayoutParams cardP = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            cardP.rightMargin = dp(8); cardP.bottomMargin = dp(62);
            dim.addView(card, cardP);
            speedMenu = dim;
            addView(dim, new FrameLayout.LayoutParams(-1, -1));
            card.setAlpha(0f); card.setTranslationY(dp(10));
            card.animate().alpha(1f).translationY(0).setDuration(160)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
        void closeSpeedMenu() {
            if (speedMenu == null) return;
            View menu = speedMenu; speedMenu = null;
            menu.animate().alpha(0f).setDuration(110)
                .withEndAction(() -> removeView(menu)).start();
        }
        void selectSpeed(int idx) {
            speedIndex = Math.max(0, Math.min(speeds.length - 1, idx));
            applySpeed(false);
        }
        void updateProgress() {
            if (!prepared || duration <= 0 || scrubbing) return;
            int pos = Math.max(0, Math.min(duration, vv.getCurrentPosition()));
            seek.setProgress((int) ((long) pos * 1000 / duration));
            curTime.setText(formatVideoTime(pos));
        }
        void updateIcons() {
            boolean playing = prepared && vv.isPlaying();
            playIcon.setType(playing ? "pause" : "play");
            centerIcon.setType(playing ? "pause" : "play");
            centerBtn.setVisibility(playing ? View.GONE : View.VISIBLE);
        }
        void togglePlay() {
            if (!prepared) { autoPlay = !autoPlay; return; }
            if (completed) {
                completed = false; vv.seekTo(0); vv.start();
            } else if (vv.isPlaying()) vv.pause();
            else vv.start();
            updateIcons();
            handler.postDelayed(this::updateIcons, 80);
        }
        void applySpeed(boolean toastIt) {
            float speed = speeds[speedIndex];
            speedBtn.setText(speedLabel(speed));
            if (player != null) {
                boolean wasPlaying = vv.isPlaying();
                try { player.setPlaybackParams(new android.media.PlaybackParams().setSpeed(speed)); }
                catch (Exception ignored) {}
                if (!wasPlaying && !completed) vv.pause(); // 暂停时改倍速不能自己播起来
            }
            if (toastIt) toast("倍速 " + speedBtn.getText());
        }
        void applyState(int pos, boolean playing, int speedIdx) {
            speedIndex = Math.max(0, Math.min(speeds.length - 1, speedIdx));
            completed = false; autoPlay = playing;
            if (prepared) {
                vv.seekTo(Math.max(0, pos));
                applySpeed(false);
                if (playing) vv.start(); else vv.pause();
            } else pendingSeek = Math.max(0, pos);
speedBtn.setText(speedLabel(speeds[speedIndex]));
            updateIcons();
            handler.postDelayed(() -> { updateIcons(); updateProgress(); }, 120);
        }
        void stopPlayer() {
            closeSpeedMenu();
            handler.removeCallbacks(tick);
            try { vv.stopPlayback(); } catch (Exception ignored) {}
        }
        void openFullscreen() {
            if (fullscreen) return;
            closeSpeedMenu();
            boolean wasPlaying = prepared && vv.isPlaying();
            int pos = prepared ? vv.getCurrentPosition() : pendingSeek;
            if (wasPlaying) vv.pause();
            updateIcons();
            FrameLayout full = new FrameLayout(MainActivity.this);
            full.setBackgroundColor(0xFF000000);
            VideoBox box = new VideoBox(path, wasPlaying);
            box.fullscreen = true;
            box.fullIcon.setType("fullscreenexit");
            box.pendingSeek = Math.max(0, pos);
            box.speedIndex = speedIndex;
            box.speedBtn.setText(speedBtn.getText());
            full.addView(box, new FrameLayout.LayoutParams(-1, -1));
            int[] vs = videoSize(path);
            setRequestedOrientation(vs[0] > vs[1]
                ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            Runnable close = () -> {
                int returnPos = box.prepared ? box.vv.getCurrentPosition() : box.pendingSeek;
                boolean returnPlaying = box.prepared && box.vv.isPlaying();
                int returnSpeed = box.speedIndex;
                box.stopPlayer();
                overlays.remove(full); root.removeView(full); updateAuditFab();
                activeVideoFullscreenClose = null;
                setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
                applyState(returnPos, returnPlaying, returnSpeed);
            };
            box.onExitFullscreen = close;
            activeVideoFullscreenClose = close;
            pushOverlay(full);
        }
    }

    // 精致卡片：白底 + 发丝描边；阴影统一压柔（弹层也不再一大坨灰影），圆角由调用处统一
    GradientDrawable softCard(int r) { return roundStroke(CARD, 0xFFE1EAE1, r); }
    void softElev(View v, int e) {
        int capped = e >= 8 ? 3 : e >= 5 ? 2 : Math.min(e, 1);
        v.setElevation(dp(capped)); v.setClipToOutline(true);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            v.setOutlineAmbientShadowColor(0xFF9DB3A4);
            v.setOutlineSpotShadowColor(0xFF9DB3A4);
        }
    }
    // 聊天信息页卡片：平整白卡、统一16圆角、发丝描边、无投影（微信式，不做液态玻璃）
    void infoCard(View v) { v.setBackground(roundStroke(CARD, 0xFFE6ECE6, 14)); v.setElevation(0); v.setClipToOutline(true); }
    void pressableInfoCard(View v) {
        infoCard(v);
        v.setOnTouchListener((view, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) view.setBackground(roundStroke(0xFFF5F8F5, 0xFFDFE8DF, 14));
            else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) infoCard(view);
            return false;
        });
    }
    // 全站底部弹层统一动画：遮罩淡入，弹层按自身高度弹簧滑入（先量高再动，不闪不跳）
    void sheetIn(FrameLayout dim, View sheet) {
        dim.setAlpha(0f);
        sheet.setAlpha(0f);
        sheet.post(() -> {
            int h = sheet.getHeight();
            if (h <= 0) h = dp(360);
            sheet.setTranslationY(h + dp(24));
            sheet.setAlpha(1f);
            dim.animate().alpha(1f).setDuration(240).start();
            sheet.animate().translationY(0).setDuration(400)
                .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
        });
    }
    Runnable sheetCloser(FrameLayout dim, View sheet) {
        final Runnable[] self = new Runnable[1];
        final boolean[] closing = {false};
        self[0] = () -> {
            if (closing[0]) return; closing[0] = true;
            if (activeSheetClose == self[0]) activeSheetClose = null;
            int h = sheet.getHeight() > 0 ? sheet.getHeight() + dp(24) : dp(420);
            dim.animate().alpha(0f).setDuration(220).start();
            sheet.animate().translationY(h).setDuration(280)
                .setInterpolator(new android.view.animation.PathInterpolator(0.55f, 0f, 1f, 0.45f))
                .withEndAction(() -> { overlays.remove(dim); root.removeView(dim); updateAuditFab(); }).start();
        };
        return self[0];
    }
    // 举报（抖音式多级理由）：先选大类，再选具体理由，选完直接提交
    void showReportSheet(String name, StringCallback onReason) {
        String[][] cats = {
            {"违法违规", "涉政敏感|违法犯罪|赌博诈骗|违禁品交易"},
            {"色情低俗", "色情内容|低俗擦边|招嫖引流|色情骚扰"},
            {"暴力血腥", "暴力伤害|血腥恐怖|危险行为|虐待动物"},
            {"辱骂攻击", "人身攻击|辱骂诅咒|歧视仇恨|网络暴力"},
            {"广告营销", "广告引流|刷单返利|虚假推广|频繁骚扰"},
            {"虚假信息", "不实信息|谣言误导|冒充他人|标题党"},
            {"侵犯权益", "侵犯隐私|侵犯肖像|侵犯著作权|泄露个人信息"},
            {"未成年人相关", "侵害未成年人|诱导未成年人|不良导向"},
            {"其他", "其他违规行为"},
        };
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col();
        sheet.setPadding(dp(12), 0, dp(12), dp(14));
        LinearLayout card = col(); card.setBackground(softCard(22)); softElev(card, 10);
        LinearLayout head = row(); head.setPadding(dp(20), dp(18), dp(12), dp(4));
        TextView back = tv("‹", 24, SUB, false); back.setGravity(Gravity.CENTER);
        back.setLayoutParams(lp(dp(30), dp(30))); back.setVisibility(View.INVISIBLE);
        head.addView(back);
        TextView title = tv("举报" + name, 17, INK, true); title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleP = lp(0, -2); titleP.weight = 1; title.setLayoutParams(titleP);
        head.addView(title);
        View spacer = new View(this); spacer.setLayoutParams(lp(dp(30), dp(30))); head.addView(spacer);
        card.addView(head);
        TextView sub = tv("请选择举报原因，管理员会在审核台处理", 13, SUB, false);
        sub.setGravity(Gravity.CENTER); sub.setPadding(dp(20), dp(2), dp(20), dp(12));
        card.addView(sub);
        View headDiv = new View(this); headDiv.setBackgroundColor(0xFFF0F3F0);
        headDiv.setLayoutParams(lp(-1, Math.max(1, dp(1) / 2))); card.addView(headDiv);
        LinearLayout list = col();
        ScrollView sv = new ScrollView(this); sv.addView(list);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false); sv.setHorizontalScrollBarEnabled(false);
        sv.setScrollbarFadingEnabled(true);
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.52f);
        sv.setLayoutParams(lp(-1, Math.min(dp(52) * cats.length, maxH)));
        card.addView(sv);
        sheet.addView(card);
        TextView cancel = tv("取消", 16, INK, true);
        cancel.setGravity(Gravity.CENTER); cancel.setBackground(softCard(22)); softElev(cancel, 6);
        cancel.setPadding(dp(16), dp(15), dp(16), dp(15));
        LinearLayout.LayoutParams cancelP = lp(-1, -2); cancelP.setMargins(0, dp(10), 0, 0); cancel.setLayoutParams(cancelP);
        sheet.addView(cancel);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        Runnable closer = sheetCloser(dim, sheet);
        activeSheetClose = closer;
        dim.setOnClickListener(v -> closer.run());
        sheet.setOnClickListener(v -> {});
        cancel.setOnClickListener(v -> closer.run());
        final Runnable[] renderCats = new Runnable[1];
        renderCats[0] = () -> {
            sv.setLayoutParams(lp(-1, Math.min(dp(52) * cats.length, maxH)));
            back.setVisibility(View.INVISIBLE);
            title.setText("举报" + name);
            sub.setText("请选择举报原因，管理员会在审核台处理");
            list.removeAllViews();
            for (int i = 0; i < cats.length; i++) {
                final String cat = cats[i][0];
                final String[] subs = cats[i][1].split("\\|");
                if (i > 0) {
                    View div = new View(this); div.setBackgroundColor(0xFFF0F3F0);
                    LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                    divP.setMargins(dp(20), 0, dp(20), 0); div.setLayoutParams(divP); list.addView(div);
                }
                LinearLayout line = row(); line.setPadding(dp(20), dp(15), dp(16), dp(15));
                TextView lab = tv(cat, 16, INK, false);
                LinearLayout.LayoutParams labP = lp(0, -2); labP.weight = 1; lab.setLayoutParams(labP);
                line.addView(lab);
                IconView chev = new IconView(this, "chevron", 0xFFB9C4B9);
                chev.setLayoutParams(lp(dp(18), dp(18))); line.addView(chev);
                pressBg(line);
                line.setOnClickListener(v -> {
                    vibrate();
                    chev.animate().translationX(dp(4)).setDuration(140)
                        .withEndAction(() -> chev.animate().translationX(0).setDuration(180).start()).start();
                    if (cat.equals("其他")) {
                        // 点其他：自己编辑举报理由
                        back.setVisibility(View.VISIBLE);
                        title.setText("其他");
                        sub.setText("请填写举报理由，管理员会在审核台处理");
                        list.removeAllViews(); sv.scrollTo(0, 0);
                        sv.setLayoutParams(lp(-1, -2));
                        LinearLayout editBox = col(); editBox.setPadding(dp(20), dp(16), dp(20), dp(18));
                        EditText reasonInput = new EditText(this);
                        reasonInput.setHint("写下具体的举报理由");
                        reasonInput.setHintTextColor(0xFF9DB3A4);
                        reasonInput.setTextSize(15); reasonInput.setTextColor(INK);
                        reasonInput.setMinLines(3); reasonInput.setGravity(Gravity.TOP);
                        reasonInput.setBackground(roundStroke(0xFFF7FAF7, 0xFFC9DCCB, 14));
                        reasonInput.setPadding(dp(14), dp(12), dp(14), dp(12));
                        editBox.addView(reasonInput);
                        TextView submit = tv("提交举报", 15, 0xFFFFFFFF, true);
                        submit.setGravity(Gravity.CENTER);
                        submit.setBackground(round(0xFF7FA98C, 20));
                        submit.setPadding(0, dp(12), 0, dp(12));
                        LinearLayout.LayoutParams subP = lp(-1, -2); subP.setMargins(0, dp(14), 0, 0);
                        submit.setLayoutParams(subP);
                        editBox.addView(submit);
                        reasonInput.addTextChangedListener(new TextWatcher() {
                            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                            public void onTextChanged(CharSequence s, int a, int b, int c) {
                                boolean has = !s.toString().trim().isEmpty();
                                submit.setBackground(round(has ? 0xFF147A45 : 0xFF7FA98C, 20));
                            }
                            public void afterTextChanged(Editable s) {}
                        });
                        submit.setOnClickListener(x -> {
                            String text = reasonInput.getText().toString().trim();
                            if (text.isEmpty()) { toast("先写举报理由"); return; }
                            closer.run();
                            new android.os.Handler().postDelayed(() -> onReason.onPick("其他·" + text), 260);
                        });
                        list.addView(editBox);
                        list.setAlpha(0f); list.setTranslationX(dp(24));
                        list.animate().alpha(1f).translationX(0).setDuration(240)
                            .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
                        reasonInput.postDelayed(() -> {
                            reasonInput.requestFocus();
                            android.view.inputmethod.InputMethodManager imm =
                                (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                            if (imm != null) imm.showSoftInput(reasonInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                        }, 280);
                        return;
                    }
                    back.setVisibility(View.VISIBLE);
                    sv.setLayoutParams(lp(-1, Math.min(dp(52) * subs.length, maxH)));
                    title.setText(cat);
                    sub.setText("请选择具体原因");
                    list.removeAllViews(); sv.scrollTo(0, 0);
                    list.setAlpha(0f); list.setTranslationX(dp(24));
                    list.animate().alpha(1f).translationX(0).setDuration(240)
                        .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
                    for (int j = 0; j < subs.length; j++) {
                        final String reason = subs[j];
                        if (j > 0) {
                            View div = new View(this); div.setBackgroundColor(0xFFF0F3F0);
                            LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                            divP.setMargins(dp(20), 0, dp(20), 0); div.setLayoutParams(divP); list.addView(div);
                        }
                        LinearLayout opt = row(); opt.setPadding(dp(20), dp(15), dp(16), dp(15));
                        TextView optLab = tv(reason, 16, INK, false);
                        LinearLayout.LayoutParams optLabP = lp(0, -2); optLabP.weight = 1; optLab.setLayoutParams(optLabP);
                        opt.addView(optLab);
                        IconView optCheck = new IconView(this, "check", GREEN);
                        optCheck.setLayoutParams(lp(dp(20), dp(20)));
                        optCheck.setAlpha(0f); optCheck.setScaleX(0.4f); optCheck.setScaleY(0.4f);
                        opt.addView(optCheck);
                        pressBg(opt);
                        final boolean[] picked = {false};
                        opt.setOnClickListener(x -> {
                            if (picked[0]) return; picked[0] = true;
                            vibrate();
                            opt.setBackground(round(0xFFE3F2E8, 12));
                            optLab.setTextColor(0xFF1F7A4D);
                            optCheck.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220)
                                .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
                            new android.os.Handler().postDelayed(() -> {
                                closer.run();
                                new android.os.Handler().postDelayed(() -> onReason.onPick(cat + "·" + reason), 260);
                            }, 240);
                        });
                        list.addView(opt);
                    }
                });
                list.addView(line);
            }
        };
        back.setOnClickListener(v -> {
            list.setAlpha(0f); list.setTranslationX(-dp(24));
            renderCats[0].run();
            list.animate().alpha(1f).translationX(0).setDuration(240)
                .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
        });
        renderCats[0].run();
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }
    void pressBg(View v) {
        v.setOnTouchListener((x, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) x.setBackgroundColor(0xFFF4F7F4);
            else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) x.setBackgroundColor(0x00000000);
            return false;
        });
    }
    // 数据分析：底部精致弹层，五块等宽数据卡
    void showAnalyticsSheet(Post p) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col();
        sheet.setPadding(dp(12), 0, dp(12), dp(14));
        LinearLayout card = col(); card.setBackground(softCard(24)); softElev(card, 10);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        // 不显示「数据分析」标题和帖子名，只留五块数据卡
        String[][] stats = {
            {"点赞", "" + p.likes}, {"收藏", "" + p.favs},
            {"评论", "" + db.commentCount(p.id)},
            {"被举报", "" + p.reportCount},
            {"状态", p.pinned ? "已置顶" : "展示中"},
        };
        LinearLayout rowStats = row(); rowStats.setPadding(0, 0, 0, 0);
        for (int i = 0; i < stats.length; i++) {
            LinearLayout cell = col(); cell.setGravity(Gravity.CENTER);
            cell.setBackground(round(0xFFF4F8F4, 16));
            cell.setPadding(dp(2), dp(10), dp(2), dp(10));
            TextView num = tv(stats[i][1], i == 4 ? 15 : 19, i == 3 && p.reportCount > 0 ? RED : INK, true);
            num.setGravity(Gravity.CENTER); num.setLayoutParams(lp(-1, -2)); num.setSingleLine(true);
            cell.addView(num);
            TextView lab = tv(stats[i][0], 12, SUB, false);
            lab.setGravity(Gravity.CENTER); lab.setLayoutParams(lp(-1, -2)); lab.setPadding(0, dp(5), 0, 0);
            cell.addView(lab);
            LinearLayout.LayoutParams cellP = lp(0, dp(80)); cellP.weight = 1; // 五块等宽等高，状态卡与左边一样大
            cellP.setMargins(i == 0 ? 0 : dp(4), 0, i == stats.length - 1 ? 0 : dp(4), 0);
            cell.setLayoutParams(cellP);
            cell.setAlpha(0f); cell.setTranslationY(dp(14));
            final int idx = i;
            cell.postDelayed(() -> cell.animate().alpha(1f).translationY(0).setDuration(300)
                .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start(), 90 + idx * 55);
            rowStats.addView(cell);
        }
        card.addView(rowStats);
        sheet.addView(card);
        TextView ok = tv("知道了", 16, 0xFFFFFFFF, true);
        ok.setGravity(Gravity.CENTER); ok.setBackground(round(GREEN, 22)); softElev(ok, 6);
        ok.setPadding(dp(16), dp(15), dp(16), dp(15));
        LinearLayout.LayoutParams okP = lp(-1, -2); okP.setMargins(0, dp(10), 0, 0); ok.setLayoutParams(okP);
        sheet.addView(ok);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        Runnable closer = sheetCloser(dim, sheet);
        activeSheetClose = closer;
        dim.setOnClickListener(v -> closer.run());
        sheet.setOnClickListener(v -> {});
        ok.setOnClickListener(v -> closer.run());
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }
    // 录音浮层（苹果审美，不按微信）：轻暗背景 + 正中间磨砂白卡（波形条+提示），
    // 「取消」胶囊移到正中间下方（没有语音转文字，右边不放东西、没有弧形区）。
    // 上滑时卡片轻微上移、波形绿->红、取消胶囊白->红连续渐变，松手发送/取消。
    FrameLayout voiceOverlay = null;
    LinearLayout voiceOverlayBlock = null;
    FrameLayout voiceBubble = null;
    View voiceTail = null;
    TextView voiceOverlayHint = null;
    TextView voiceCancelZone = null;
    FrameLayout voiceArc = null;
    View[] voiceBars = null;
    GradientDrawable[] voiceBarBgs = null;
    GradientDrawable voicePillBg = null;
    boolean voiceEntranceRunning = false;
    float voiceLastProg = -1f;
    android.os.Handler voiceAnimHandler = null;
    Runnable voiceAnimTick = null;
    boolean voiceOverlayCancel = false;
    void startVoiceOverlay() {
        stopVoiceOverlay(true);
        voiceOverlayCancel = false;
        voiceArc = null; voiceTail = null;
        FrameLayout ov = new FrameLayout(this);
        ov.setClickable(false); ov.setFocusable(false);
        ov.setBackgroundColor(0x4D000000);
        // 正中间磨砂白卡：波形条在上、提示在下，大圆角+柔和阴影
        LinearLayout block = col(); block.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout card = new FrameLayout(this);
        card.setBackground(round(0xF5FFFFFF, 28)); card.setElevation(dp(14));
        LinearLayout cardInner = col(); cardInner.setGravity(Gravity.CENTER_HORIZONTAL);
        cardInner.setPadding(dp(20), dp(20), dp(20), dp(16));
        LinearLayout bars = row(); bars.setGravity(Gravity.CENTER);
        bars.setLayoutParams(lp(-2, dp(40)));
        voiceBars = new View[9]; voiceBarBgs = new GradientDrawable[9]; voiceLastProg = -1f;
        int[] baseH = {10, 18, 28, 36, 40, 36, 28, 18, 10};
        for (int i = 0; i < 9; i++) {
            View bar = new View(this);
            voiceBarBgs[i] = round(GREEN, 3);
            bar.setBackground(voiceBarBgs[i]);
            LinearLayout.LayoutParams bp = lp(dp(5), dp(baseH[i]));
            bp.setMargins(dp(3), 0, dp(3), 0); bar.setLayoutParams(bp);
            bars.addView(bar); voiceBars[i] = bar;
        }
        cardInner.addView(bars);
        voiceOverlayHint = tv("松手发语音，上滑取消", 13, SUB, false);
        voiceOverlayHint.setGravity(Gravity.CENTER);
        voiceOverlayHint.setPadding(0, dp(12), 0, 0);
        cardInner.addView(voiceOverlayHint);
        card.addView(cardInner, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        card.setLayoutParams(lp(dp(216), -2));
        block.addView(card);
        voiceBubble = card;
        FrameLayout.LayoutParams blockP = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        blockP.setMargins(0, 0, 0, dp(110));
        ov.addView(block, blockP);
        voiceOverlayBlock = block;
        // 取消胶囊：正中间（横向居中），在输入栏上方；上滑到取消时变红
        voiceCancelZone = tv("取消", 15, INK, true);
        voiceCancelZone.setGravity(Gravity.CENTER);
        voicePillBg = round(0xE6FFFFFF, 20);
        voiceCancelZone.setBackground(voicePillBg);
        voiceCancelZone.setElevation(dp(8));
        FrameLayout.LayoutParams pillP = new FrameLayout.LayoutParams(dp(116), dp(40),
            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        pillP.setMargins(0, 0, 0, dp(104));
        ov.addView(voiceCancelZone, pillP);
        voiceOverlay = ov;
        root.addView(ov, new FrameLayout.LayoutParams(-1, -1));
        bringCallFloatingToFront(); // v95 录音浮层也不许盖住通话小窗
        // 苹果式入场：淡入 + 轻微缩放上移，时长收短（v64）按下立刻有反应、
        // 短按松手时入场已基本走完，不和退场动画打架闪烁
        ov.setAlpha(0f);
        block.setAlpha(0f); block.setScaleX(0.94f); block.setScaleY(0.94f); block.setTranslationY(dp(12));
        voiceCancelZone.setAlpha(0f); voiceCancelZone.setTranslationY(dp(18));
        voiceEntranceRunning = true;
        ov.animate().alpha(1f).setDuration(160).start();
        block.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0).setDuration(300)
            .setInterpolator(new android.view.animation.PathInterpolator(0.16f, 1f, 0.3f, 1f))
            .withEndAction(() -> voiceEntranceRunning = false).start();
        voiceCancelZone.animate().alpha(1f).translationY(0).setDuration(300).setStartDelay(20)
            .setInterpolator(new android.view.animation.PathInterpolator(0.16f, 1f, 0.3f, 1f)).start();
        voiceAnimHandler = new android.os.Handler();
        final float[] phase = {0f};
        voiceAnimTick = () -> {
            if (voiceOverlay != ov) return;
            phase[0] += 0.16f;
            for (int i = 0; i < voiceBars.length; i++) {
                float f = 0.30f + 0.70f * (float) Math.abs(Math.sin(phase[0] + i * 0.55));
                voiceBars[i].setScaleY(f);
            }
            voiceAnimHandler.postDelayed(voiceAnimTick, 16);
        };
        voiceAnimHandler.post(voiceAnimTick);
    }
    // 上滑跟手：dy 为手指相对按下点的纵向位移（上滑为负）。
    // 波形/提示/取消胶囊随上滑距离连续渐变（绿->红、白->红），越过阈值才算取消，
    // 回落阈值更低（迟滞）防临界抖动。没有转文字，上滑就是取消。
    boolean updateVoiceSlide(float dy) {
        if (voiceOverlay == null) return false;
        float up = -dy;
        boolean cancel = voiceOverlayCancel ? up > dp(52) : up > dp(76);
        float prog = Math.max(0f, Math.min(1f, up / dp(76)));
        // 根源修复（v64）：旧版每个 MOVE 事件新建 ArgbEvaluator + 11 个 GradientDrawable，
        // 高频滑动时 GC 抖动、跟手发涩。现复用已有 drawable 只改颜色，
        // 入场动画只在第一次滑动时取消一次，不再每帧 cancel。
        if (voiceEntranceRunning) {
            voiceEntranceRunning = false;
            if (voiceOverlayBlock != null) { voiceOverlayBlock.animate().cancel(); voiceOverlayBlock.setAlpha(1f); }
            if (voiceCancelZone != null) { voiceCancelZone.animate().cancel(); voiceCancelZone.setAlpha(1f); }
            if (voiceOverlay != null) { voiceOverlay.animate().cancel(); voiceOverlay.setAlpha(1f); }
        }
        if (Math.abs(prog - voiceLastProg) > 0.004f) {
            voiceLastProg = prog;
            android.animation.ArgbEvaluator ev = new android.animation.ArgbEvaluator();
            int waveColor = (Integer) ev.evaluate(prog, GREEN, RED);
            if (voiceBarBgs != null) for (GradientDrawable g : voiceBarBgs) g.setColor(waveColor);
            if (voiceCancelZone != null && voicePillBg != null) {
                voicePillBg.setColor((Integer) ev.evaluate(prog, 0xE6FFFFFF, RED));
                voiceCancelZone.setTextColor((Integer) ev.evaluate(prog, INK, 0xFFFFFFFF));
            }
        }
        if (voiceOverlayBlock != null) {
            voiceOverlayBlock.setTranslationY(-dp(14) * prog);
            float sc = 1f + 0.02f * prog;
            voiceOverlayBlock.setScaleX(sc); voiceOverlayBlock.setScaleY(sc);
        }
        if (voiceCancelZone != null) {
            voiceCancelZone.setTranslationY(-dp(6) * prog);
            float sc = 1f + 0.05f * prog;
            voiceCancelZone.setScaleX(sc); voiceCancelZone.setScaleY(sc);
        }
        if (cancel != voiceOverlayCancel) {
            voiceOverlayCancel = cancel;
            if (voiceOverlayHint != null) {
                voiceOverlayHint.setText(cancel ? "松手取消" : "松手发语音，上滑取消");
                voiceOverlayHint.setTextColor(cancel ? RED : SUB);
            }
            if (cancel) vibrate();
        }
        return cancel;
    }
    void stopVoiceOverlay() { stopVoiceOverlay(false); }
    void stopVoiceOverlay(boolean immediate) {
        if (voiceAnimHandler != null && voiceAnimTick != null) voiceAnimHandler.removeCallbacks(voiceAnimTick);
        voiceAnimHandler = null; voiceAnimTick = null;
        if (voiceOverlay != null) {
            FrameLayout ov = voiceOverlay;
            voiceOverlay = null; voiceOverlayBlock = null; voiceBubble = null; voiceTail = null;
            voiceOverlayHint = null; voiceCancelZone = null; voiceBars = null; voiceBarBgs = null;
            voicePillBg = null; voiceEntranceRunning = false; voiceLastProg = -1f;
            voiceOverlayCancel = false; voiceArc = null;
            if (immediate) root.removeView(ov);
            else ov.animate().alpha(0f).scaleX(0.985f).scaleY(0.985f).setDuration(160)
                .setInterpolator(new android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f))
                .withEndAction(() -> root.removeView(ov)).start();
        }
    }
    // 松手同帧变形退场（v64）：mode 0=取消 1=发送 2=太短。
    // 根源修复：旧版松手先在主线程同步 MediaRecorder.stop()（常卡几百毫秒），
    // 再叠一个「已取消/发送中→发送成功」深色方块弹窗和浮层淡出重叠，
    // 就是松手反应慢、动画不丝滑。现在松手第一帧浮层自己变形成结果状态
    // （提示字立刻变已取消/发送成功、波形收拢定色）再整体顺滑退场，
    // 不再叠第二个弹窗；录音停止/删文件/入库由调用方放到后台线程。
    void finishVoiceOverlay(int mode) {
        if (voiceAnimHandler != null && voiceAnimTick != null) voiceAnimHandler.removeCallbacks(voiceAnimTick);
        voiceAnimHandler = null; voiceAnimTick = null;
        FrameLayout ov = voiceOverlay;
        if (ov == null) return;
        LinearLayout block = voiceOverlayBlock;
        TextView pill = voiceCancelZone;
        TextView hint = voiceOverlayHint;
        View[] bars = voiceBars; GradientDrawable[] bgs = voiceBarBgs;
        voiceOverlay = null; voiceOverlayBlock = null; voiceBubble = null; voiceTail = null;
        voiceOverlayHint = null; voiceCancelZone = null; voiceBars = null; voiceBarBgs = null;
        voicePillBg = null; voiceEntranceRunning = false; voiceLastProg = -1f;
        voiceOverlayCancel = false; voiceArc = null;
        ov.animate().cancel();
        if (block != null) block.animate().cancel();
        if (pill != null) pill.animate().cancel();
        // 结果状态同帧落定：提示字、波形颜色/收拢
        if (hint != null) {
            hint.setText(mode == 0 ? "已取消" : mode == 1 ? "发送成功" : "说话时间太短");
            hint.setTextColor(mode == 1 ? GREEN : RED);
        }
        if (bgs != null) for (GradientDrawable g : bgs) g.setColor(mode == 1 ? GREEN : RED);
        if (bars != null) for (View bar : bars)
            bar.animate().scaleY(0.22f).setDuration(180)
                .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
        // 整体退场：取消时卡片向取消胶囊方向收拢下沉，发送时轻微上浮；
        // alpha 曲线前段保持、末段落下，结果字看得清又不拖沓
        android.view.animation.PathInterpolator exit =
            new android.view.animation.PathInterpolator(0.55f, 0f, 0.2f, 1f);
        ov.animate().alpha(0f).setDuration(280).setInterpolator(exit)
            .withEndAction(() -> root.removeView(ov)).start();
        if (block != null)
            block.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f)
                .translationY(mode == 0 ? dp(30) : mode == 1 ? -dp(16) : dp(10))
                .setDuration(280).setInterpolator(exit).start();
        if (pill != null)
            pill.animate().alpha(0f)
                .scaleX(mode == 0 ? 1.1f : 0.96f).scaleY(mode == 0 ? 1.1f : 0.96f)
                .translationY(mode == 0 ? dp(8) : dp(16))
                .setDuration(280).setInterpolator(exit).start();
    }

    // 微信式深色小方块弹窗：已取消 / 发送中 / 发送成功 / 说话时间太短
    View weChatToastView = null;
    android.os.Handler weChatToastHandler = null;
    Runnable weChatToastHide = null;
    void showWeChatToast(String icon, String text) {
        if (weChatToastHandler != null && weChatToastHide != null)
            weChatToastHandler.removeCallbacks(weChatToastHide);
        if (weChatToastView != null) { root.removeView(weChatToastView); weChatToastView = null; }
        FrameLayout ov = new FrameLayout(this);
        ov.setClickable(false); ov.setFocusable(false);
        LinearLayout block = col(); block.setGravity(Gravity.CENTER);
        block.setBackground(round(0xE62E332F, 14)); block.setElevation(dp(10));
        block.setPadding(dp(14), dp(18), dp(14), dp(16));
        if ("loading".equals(icon)) {
            ProgressBar spin = new ProgressBar(this);
            spin.setIndeterminate(true);
            spin.getIndeterminateDrawable().setColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
            spin.setLayoutParams(lp(dp(42), dp(42)));
            block.addView(spin);
        } else {
            IconView iv = new IconView(this, icon, 0xFFFFFFFF);
            iv.setLayoutParams(lp(dp(46), dp(46)));
            block.addView(iv);
        }
        TextView lab = tv(text, 15, 0xFFFFFFFF, false);
        lab.setGravity(Gravity.CENTER); lab.setPadding(0, dp(12), 0, 0);
        block.addView(lab);
        FrameLayout.LayoutParams blockP = new FrameLayout.LayoutParams(dp(132), dp(132), Gravity.CENTER);
        blockP.setMargins(0, 0, 0, dp(60));
        ov.addView(block, blockP);
        weChatToastView = ov;
        root.addView(ov, new FrameLayout.LayoutParams(-1, -1));
        bringCallFloatingToFront(); // v95 提示浮层也不许盖住通话小窗
        ov.setAlpha(0f); block.setScaleX(0.88f); block.setScaleY(0.88f);
        ov.animate().alpha(1f).setDuration(150).start();
        block.animate().scaleX(1f).scaleY(1f).setDuration(210)
            .setInterpolator(new android.view.animation.OvershootInterpolator(1.3f)).start();
        weChatToastHandler = new android.os.Handler();
        weChatToastHide = () -> {
            if (weChatToastView != ov) return;
            ov.animate().alpha(0f).setDuration(180)
                .withEndAction(() -> { root.removeView(ov); if (weChatToastView == ov) weChatToastView = null; }).start();
        };
        weChatToastHandler.postDelayed(weChatToastHide, "loading".equals(icon) ? 650 : 950);
    }
    // 语音发送成功：先发送中深色方块，再发送成功打勾（微信式）
    void showVoiceSentToast() {
        showWeChatToast("loading", "发送中");
        new android.os.Handler().postDelayed(() -> showWeChatToast("check", "发送成功"), 480);
    }

    // 微信式底部弹层：遮罩淡入、菜单从底部滑入，选项卡片+独立取消卡片，红色危险项
    void showWeChatSheet(String title, String message, String[] labels, boolean[] reds, Runnable[] actions) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col();
        sheet.setPadding(dp(12), 0, dp(12), dp(14));
        LinearLayout card = col();
        card.setBackground(softCard(22)); softElev(card, 10);
        if (title != null && !title.isEmpty()) {
            TextView t = tv(title, 16, INK, true); t.setGravity(Gravity.CENTER);
            t.setPadding(dp(20), dp(18), dp(20), message == null || message.isEmpty() ? dp(16) : dp(5));
            card.addView(t);
        }
        if (message != null && !message.isEmpty()) {
            TextView m = tv(message, 13, SUB, false); m.setGravity(Gravity.CENTER);
            m.setLineSpacing(dp(3), 1f);
            m.setPadding(dp(24), dp(2), dp(24), dp(16));
            card.addView(m);
        }
        final Runnable[] closer = new Runnable[1];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            if (i > 0 || (title != null && !title.isEmpty()) || (message != null && !message.isEmpty())) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F3F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(18), 0, dp(18), 0); div.setLayoutParams(divP); card.addView(div);
            }
            TextView opt = tv(labels[i], 16, reds != null && reds[i] ? 0xFFFA5151 : INK, false);
            opt.setGravity(Gravity.CENTER); opt.setPadding(dp(16), dp(16), dp(16), dp(16));
            pressBg(opt);
            opt.setOnClickListener(v -> {
                Runnable act = actions != null && idx < actions.length ? actions[idx] : null;
                if (closer[0] != null) closer[0].run();
                if (act != null) new android.os.Handler().postDelayed(act, 280);
            });
            card.addView(opt);
        }
        sheet.addView(card);
        TextView cancel = tv("取消", 16, INK, true);
        cancel.setGravity(Gravity.CENTER); cancel.setBackground(softCard(22)); softElev(cancel, 6);
        cancel.setPadding(dp(16), dp(15), dp(16), dp(15));
        LinearLayout.LayoutParams cancelP = lp(-1, -2); cancelP.setMargins(0, dp(10), 0, 0); cancel.setLayoutParams(cancelP);
        sheet.addView(cancel);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        cancel.setOnClickListener(v -> closer[0].run());
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }

    // 头像预览：黑底大圆 + 底部菜单（上传新头像/取消），淡入缩放
    // pathHolder 非空时选图结果写回 holder 并回调 refresh；canUpload=false 时只看不换
    void showAvatarPreview(String name, String pathOverride, boolean canUpload, String[] pathHolder, Runnable refresh) {
        String path = pathOverride;
        if (path == null) { String[] prof = db.profile(name); path = prof.length > 5 ? prof[5] : ""; }
        FrameLayout full = new FrameLayout(this);
        full.setBackgroundColor(0xFF000000);
        full.setAlpha(0f);
        FrameLayout bigHolder = new FrameLayout(this);
        FrameLayout.LayoutParams bigP = new FrameLayout.LayoutParams(dp(260), dp(260), Gravity.CENTER);
        bigP.setMargins(0, 0, 0, dp(80));
        full.addView(bigHolder, bigP);
        if (path != null && !path.isEmpty() && new java.io.File(path).exists()) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Bitmap bm = cachedBitmap(path, dp(520)); if (bm != null) iv.setImageBitmap(bm);
            iv.setOutlineProvider(new ViewOutlineProvider() {
                public void getOutline(View view, Outline outline) { outline.setOval(0, 0, view.getWidth(), view.getHeight()); }
            });
            iv.setClipToOutline(true);
            bigHolder.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else {
            bigHolder.addView(avatar(name, 260), new FrameLayout.LayoutParams(-1, -1));
        }
        final Runnable[] closer = new Runnable[1];
        closer[0] = () -> {
            if (activeSheetClose == closer[0]) activeSheetClose = null;
            full.animate().alpha(0f).setDuration(200)
                .withEndAction(() -> { overlays.remove(full); root.removeView(full); updateAuditFab(); }).start();
        };
        activeSheetClose = closer[0];
        if (canUpload) {
            LinearLayout menu = col();
            menu.setGravity(Gravity.CENTER_HORIZONTAL);
            menu.setPadding(dp(10), 0, dp(10), dp(38));
            TextView upload = tv("上传新头像", 16, 0xFFFFFFFF, true);
            upload.setGravity(Gravity.CENTER);
            upload.setBackground(round(0xFF2B2B2B, 16)); upload.setPadding(0, dp(13), 0, dp(13));
            upload.setLayoutParams(lp(dp(220), -2));
            menu.addView(upload);
            TextView cancel = tv("取消", 16, 0xFFCCCCCC, false);
            cancel.setGravity(Gravity.CENTER);
            cancel.setBackground(round(0xFF2B2B2B, 16)); cancel.setPadding(0, dp(13), 0, dp(13));
            LinearLayout.LayoutParams cancelP = lp(dp(220), -2); cancelP.setMargins(0, dp(10), 0, 0); cancel.setLayoutParams(cancelP);
            menu.addView(cancel);
            FrameLayout.LayoutParams menuP = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
            full.addView(menu, menuP);
            menu.setTranslationY(dp(180));
            menu.animate().translationY(0).setDuration(300)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
            upload.setOnClickListener(x -> {
                pendingAvatarPath = pathHolder;
                pendingAvatarRefresh = refresh;
                closer[0].run();
                new android.os.Handler().postDelayed(this::pickAvatar, 220);
            });
            cancel.setOnClickListener(x -> closer[0].run());
            menu.setOnClickListener(x -> {});
        }
        full.setOnClickListener(x -> closer[0].run());
        bigHolder.setOnClickListener(x -> closer[0].run());
        pushOverlay(full);
        bigHolder.setScaleX(0.82f); bigHolder.setScaleY(0.82f);
        full.animate().alpha(1f).setDuration(220).start();
        bigHolder.animate().scaleX(1f).scaleY(1f).setDuration(320)
            .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    void vibrate() { try { android.os.Vibrator v = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE); if (v != null) v.vibrate(12); } catch (Exception ignored) {} }
    String me() { return prefs.getString("nickname", ""); }
    // 本地四号互通：同一手机四个账号共用一份本地数据，但备注/拉黑/未读/隐藏/置顶/背景等按账号隔离
    String acctKeyFor(String owner, String prefix, String other) {
        return prefix + (owner == null ? "" : owner) + "\u0001" + (other == null ? "" : other);
    }
    String acctKey(String prefix, String other) { return acctKeyFor(me(), prefix, other); }
    boolean loggedIn() { return !me().isEmpty(); }
    boolean isAdmin() { return prefs.getBoolean("admin", false); }

    // v100 精致未读角标：微信式红色数字胶囊（白描边、11sp 粗字、>99 显示 99+），
    // 底部消息、消息列表头像、切换账号列表、审核台共用同一套，不再是粗糙小圆点。
    int unreadCountFor(String owner, String peer) {
        if (prefs == null || !prefs.getBoolean(acctKeyFor(owner, "unread_chat_", peer), false)) return 0;
        return Math.max(1, prefs.getInt(acctKeyFor(owner, "unread_count_", peer), 1));
    }
    int totalUnreadFor(String owner) {
        if (owner == null || owner.isEmpty()) return 0;
        int total = 0;
        for (String peer : db.peers(owner))
            if (!prefs.getBoolean(acctKeyFor(owner, "hidden_chat_", peer), false))
                total += unreadCountFor(owner, peer);
        return total;
    }
    TextView unreadBadge(int count) {
        TextView b = tv(count > 99 ? "99+" : "" + count, 11, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER); b.setSingleLine(true); b.setIncludeFontPadding(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFFA5151); bg.setCornerRadius(dp(9));
        bg.setStroke(Math.max(1, dp(1)), 0xFFFFFFFF);
        b.setBackground(bg);
        b.setMinWidth(dp(18)); b.setMinHeight(dp(18));
        b.setPadding(dp(5), 0, dp(5), 0);
        return b;
    }
    // v100 快捷切换账号：同一手机四个账号点一下直接切，不用退出再输昵称+PIN 重新登录
    void switchAccount(String name) {
        if (name == null || name.isEmpty() || name.equals(me())) return;
        prefs.edit().putString("nickname", name).putBoolean("admin", db.isAdminAccount(name)).apply();
        query = ""; postsQuery = ""; messagesQuery = ""; messagesSection = ""; boardFilter = null; followingOnly = false;
        vibrate(); invalidateAllTabs(); updateAuditFab(); showTab(4);
        toast("已切换到 " + name);
    }
    View accountSwitchRow(String[] m, Runnable closeSheet) {
        boolean current = m[0].equals(me());
        LinearLayout line = row(); line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(6), dp(10), dp(6), dp(10)); line.setClipChildren(false); line.setClipToPadding(false);
        FrameLayout avBox = new FrameLayout(this); avBox.setClipChildren(false); avBox.setClipToPadding(false);
        avBox.addView(avatar(m[0], 44), new FrameLayout.LayoutParams(dp(44), dp(44)));
        int unread = totalUnreadFor(m[0]);
        if (unread > 0) {
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, dp(18), Gravity.TOP | Gravity.END);
            bp.setMargins(0, -dp(5), -dp(7), 0);
            avBox.addView(unreadBadge(unread), bp);
        }
        line.addView(avBox);
        LinearLayout info = col(); info.setPadding(dp(12), 0, dp(8), 0);
        LinearLayout nameRow = row(); nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView nm = tv(m[0], 16, INK, true); nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
        nameRow.addView(nm);
        if (m[1].equals("1")) {
            TextView badge = tv("管理员", 11, 0xFF1F7A4D, true);
            badge.setBackground(round(LIGHT, 10)); badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            LinearLayout.LayoutParams badgeP = lp(-2, -2); badgeP.setMargins(dp(8), 0, 0, 0);
            badge.setLayoutParams(badgeP); nameRow.addView(badge);
        }
        info.addView(nameRow);
        TextView sub = tv("ID: " + db.profile(m[0])[2] + (unread > 0 ? " · " + unread + " 条未读" : ""), 13, SUB, false);
        sub.setPadding(0, dp(2), 0, 0); info.addView(sub);
        LinearLayout.LayoutParams ip = lp(0, -2); ip.weight = 1; info.setLayoutParams(ip);
        line.addView(info);
        TextView act = tv(current ? "当前" : "切换 ›", 13, current ? GREEN : SUB, true);
        if (current) { act.setBackground(round(LIGHT, 14)); act.setPadding(dp(10), dp(5), dp(10), dp(5)); }
        line.addView(act);
        if (!current) {
            pressBg(line);
            line.setOnClickListener(v -> {
                if (closeSheet != null) { closeSheet.run(); new android.os.Handler().postDelayed(() -> switchAccount(m[0]), 240); }
                else switchAccount(m[0]);
            });
        }
        return line;
    }
    void showAccountSwitcher() {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col();
        sheet.setPadding(dp(12), 0, dp(12), dp(14));
        LinearLayout card = col(); card.setBackground(softCard(22)); softElev(card, 10);
        card.setPadding(dp(14), dp(16), dp(14), dp(8));
        TextView title = tv("切换账号", 17, INK, true); title.setGravity(Gravity.CENTER); card.addView(title);
        TextView sub = tv("点一下直接切换，不用退出重新登录", 13, SUB, false);
        sub.setGravity(Gravity.CENTER); sub.setPadding(0, dp(5), 0, dp(8)); card.addView(sub);
        final Runnable[] closer = new Runnable[1];
        java.util.List<String[]> members = db.accounts();
        for (int i = 0; i < members.size(); i++) {
            if (i > 0) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F3F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(58), 0, dp(6), 0); div.setLayoutParams(divP); card.addView(div);
            }
            card.addView(accountSwitchRow(members.get(i), () -> { if (closer[0] != null) closer[0].run(); }));
        }
        View div2 = new View(this); div2.setBackgroundColor(0xFFF0F3F0);
        LinearLayout.LayoutParams div2P = lp(-1, Math.max(1, dp(1) / 2));
        div2P.setMargins(dp(6), dp(6), dp(6), 0); div2.setLayoutParams(div2P); card.addView(div2);
        TextView add = tv(members.size() >= 4 ? "添加账号（已满 4 人）" : "＋ 添加账号", 15, members.size() >= 4 ? SUB : GREEN, true);
        add.setGravity(Gravity.CENTER); add.setPadding(0, dp(14), 0, dp(14)); pressBg(add);
        add.setOnClickListener(v -> {
            if (members.size() >= 4) { toast("宿舍 Beta 已满 4 人"); return; }
            if (closer[0] != null) closer[0].run();
            new android.os.Handler().postDelayed(this::showLogin, 260);
        });
        card.addView(add);
        sheet.addView(card);
        TextView logout = tv("退出登录", 15, 0xFFFA5151, false);
        logout.setGravity(Gravity.CENTER); logout.setBackground(softCard(22)); softElev(logout, 6);
        logout.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams logoutP = lp(-1, -2); logoutP.setMargins(0, dp(10), 0, 0); logout.setLayoutParams(logoutP);
        logout.setOnClickListener(v -> {
            if (closer[0] != null) closer[0].run();
            new android.os.Handler().postDelayed(() -> {
                prefs.edit().remove("nickname").remove("admin").apply();
                query = ""; postsQuery = ""; messagesQuery = ""; messagesSection = "";
                invalidateAllTabs(); updateAuditFab(); showTab(4);
            }, 240);
        });
        sheet.addView(logout);
        TextView cancel = tv("取消", 16, INK, true);
        cancel.setGravity(Gravity.CENTER); cancel.setBackground(softCard(22)); softElev(cancel, 6);
        cancel.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams cancelP = lp(-1, -2); cancelP.setMargins(0, dp(10), 0, 0); cancel.setLayoutParams(cancelP);
        sheet.addView(cancel);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        cancel.setOnClickListener(v -> closer[0].run());
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }

    View avatar(String name, int size) {
        if (isGroupPeer(name)) {
            // 微信式群头像：成员头像 2x2 拼图，圆角方形
            FrameLayout box = new FrameLayout(this);
            box.setBackground(round(0xFFDCE8DE, Math.max(6, size / 6)));
            box.setClipToOutline(true);
            box.setOutlineProvider(new ViewOutlineProvider() {
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(Math.max(6, size / 6)));
                }
            });
            java.util.List<String[]> members = db == null ? new ArrayList<>() : db.groupMembers(groupCodeOf(name));
            int cell = Math.max(10, (size - 6) / 2);
            int[][] pos = {{2, 2}, {size - cell - 2, 2}, {2, size - cell - 2}, {size - cell - 2, size - cell - 2}};
            if (members.isEmpty()) {
                TextView t = tv("群", Math.max(11, size * 38 / 100), 0xFF2F7D4F, true);
                t.setGravity(Gravity.CENTER);
                box.addView(t, new FrameLayout.LayoutParams(-1, -1));
            } else {
                for (int i = 0; i < Math.min(4, members.size()); i++) {
                    View av = avatar(members.get(i)[0], cell);
                    FrameLayout.LayoutParams ap = new FrameLayout.LayoutParams(dp(cell), dp(cell));
                    ap.setMargins(dp(pos[i][0]), dp(pos[i][1]), 0, 0);
                    box.addView(av, ap);
                }
            }
            box.setLayoutParams(lp(dp(size), dp(size)));
            return box;
        }
        if (db != null && !name.isEmpty()) {
            // v101 根源修复：旧版 avatarPathCache 首次渲染就把空路径/旧路径缓存住且永不失效，
            // 上传新头像存进数据库后 avatar() 还读缓存里的空路径，全站一直是字母头像，看着像没上传。
            // 现在保存头像时同步更新缓存（saveAvatar/updateProfile），且缓存为空/文件已不存在时回查数据库，
            // 旧版已上传但没显示的头像装上 v101 也能直接显示，不用重新上传。
            String avatarPath = avatarPathCache.get(name);
            if (avatarPath == null || avatarPath.isEmpty() || !new java.io.File(avatarPath).exists()) {
                String[] prof = db.profile(name);
                avatarPath = prof.length > 5 ? prof[5] : "";
                avatarPathCache.put(name, avatarPath);
            }
            if (!avatarPath.isEmpty() && new java.io.File(avatarPath).exists()) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Bitmap bm = cachedBitmap(avatarPath, dp(Math.max(size, 48)));
                if (bm == null) { avatarPathCache.remove(name); }
                else iv.setImageBitmap(bm);
                iv.setOutlineProvider(new ViewOutlineProvider() {
                    public void getOutline(View view, Outline outline) { outline.setOval(0, 0, view.getWidth(), view.getHeight()); }
                });
                iv.setClipToOutline(true);
                iv.setLayoutParams(lp(dp(size), dp(size)));
                if (bm != null) return iv;
                // 图片读不出来就落回下面的字母头像，不留一个空白圆圈
            }
        }
        TextView a = tv(name.isEmpty() ? "?" : name.substring(0, 1), Math.max(10, size * 38 / 100), 0xFFFFFFFF, true);
        a.setGravity(Gravity.CENTER);
        int[] cs = {0xFF7FB069, 0xFF6C9BC5, 0xFFF2C14E, 0xFFE08E79, 0xFF9B8EC4};
        GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL);
        g.setColor(cs[Math.abs(name.hashCode()) % cs.length]); a.setBackground(g);
        a.setLayoutParams(lp(dp(size), dp(size))); return a;
    }
    TextView chip(String s, boolean sel) {
        TextView c = tv(s, 14, sel ? 0xFFFFFFFF : INK, sel);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(15), dp(7), dp(15), dp(7)); c.setBackground(round(sel ? GREEN : LIGHT, 20)); return c;
    }
    EditText input(String hint, boolean multi) {
        EditText e = new EditText(this); e.setHint(hint); e.setTextSize(15); e.setTextColor(INK);
        e.setVerticalScrollBarEnabled(false); e.setHorizontalScrollBarEnabled(false);
        e.setHintTextColor(0xFF6E7F73);
        e.setBackground(roundStroke(CARD, 0xFFB9CDBD, 14));
        e.setElevation(0); e.setStateListAnimator(null); // 去掉聚焦阴影，左右无切割感
        e.setPadding(dp(14), dp(11), dp(14), dp(11));
        if (multi) { e.setMinLines(4); e.setGravity(Gravity.TOP); } else e.setSingleLine(true);
        e.setOnFocusChangeListener((v, has) ->
            e.setBackground(roundStroke(CARD, has ? GREEN : 0xFFB9CDBD, 14)));
        return e;
    }
    // 标签解析：用 # 分隔（也兼容空格/逗号旧写法），存逗号连接，详情显示 #标签
    static String parseTags(String raw) {
        if (raw == null) return "";
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (String t : raw.split("[#\uFF03\\s,\uFF0C]+")) {
            String x = t.trim(); if (!x.isEmpty()) out.add(x);
        }
        return String.join(",", out);
    }
    static String tagsForEdit(String stored) {
        String parsed = parseTags(stored);
        return parsed.isEmpty() ? "" : "#" + parsed.replace(",", "#");
    }
    static String tagsForShow(String stored) {
        String parsed = parseTags(stored);
        return parsed.isEmpty() ? "" : "#" + parsed.replace(",", " #");
    }
    // 金额格式化：≥0、两位小数；空/非法返回空
    static String formatPrice(String raw) {
        if (raw == null) return "";
        String x = raw.trim();
        if (x.isEmpty() || x.equals(".")) return "";
        try {
            java.math.BigDecimal v = new java.math.BigDecimal(x);
            if (v.signum() < 0) return "";
            return v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
        } catch (Exception e) { return ""; }
    }
    TextView primaryBtn(String s) {
        TextView b = tv(s, 15, 0xFFFFFFFF, true); b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(11), dp(16), dp(11)); b.setBackground(round(GREEN, 20)); return b;
    }
    // 发送胶囊：评论区与私信一致的绿色胶囊白字
    TextView sendCapsule() {
        TextView b = tv("发送", 14, 0xFFFFFFFF, true); b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(8), dp(14), dp(8)); b.setBackground(round(GREEN, 18)); return b;
    }
    // 返回按钮：图标在固定方框内居中，与头像/标题垂直对齐（不再用文字‹，避免基线偏移）
    FrameLayout backBtn() {
        FrameLayout box = new FrameLayout(this);
        IconView iv = new IconView(this, "back", INK);
        box.addView(iv, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        box.setLayoutParams(lp(dp(38), dp(38)));
        box.setOnClickListener(v -> { if (!popDetailAnimated()) popOverlay(); });
        return box;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(0xFFFFFFFF);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        }
        db = new Db(this); prefs = getSharedPreferences("forum", MODE_PRIVATE); api = new LocalForumApi();
        // 首帧就按系统栏高度让位，不等 insets 回调（否则首屏上下会被系统区削一截再跳）
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            int sid = getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (sid > 0) sysTopPx = getResources().getDimensionPixelSize(sid);
            int nid = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            if (nid > 0) sysBottomPx = getResources().getDimensionPixelSize(nid);
        }
        root = new FrameLayout(this); root.setBackgroundColor(BG); root.setClipChildren(false); root.setClipToPadding(false);
        if (android.os.Build.VERSION.SDK_INT >= 30) root.setPadding(0, sysTopPx, 0, sysBottomPx);
        LinearLayout main = col(); main.setClipChildren(false); main.setClipToPadding(false);
        content = col(); content.setLayoutParams(lp(-1, 0)); ((LinearLayout.LayoutParams) content.getLayoutParams()).weight = 1;
        navBar = row(); navBar.setBackgroundColor(CARD); navBar.setPadding(dp(4), dp(2), dp(4), dp(6)); navBar.setClipChildren(false); navBar.setClipToPadding(false);
        main.addView(content); main.addView(navBar);
        root.addView(main, new FrameLayout.LayoutParams(-1, -1));
        // v72：不再加上下填充条。填充条盖在内容上层，位置稍有偏差就削掉
        // 帖子页顶部关注/推荐和底部导航（真机截图上下同时被削就是它）。
        // 状态栏区由 root 底色 BG + statusBarColor 呈现，系统导航区由
        // navigationBarColor 白色呈现，root padding 只负责让位、绝不遮挡。
        // 审核台悬浮在导航右上方（网页版式），只有管理员可见，带待审核角标
        auditFab = row();
        auditFab.setGravity(Gravity.CENTER_VERTICAL);
        auditFab.setPadding(dp(14), dp(9), dp(12), dp(9));
        auditFab.setBackground(roundStroke(CARD, 0xFFE1E8E1, 24));
        auditFab.setElevation(dp(3));
        IconView shield = new IconView(this, "shield", INK);
        shield.setLayoutParams(lp(dp(20), dp(20)));
        auditFab.addView(shield);
        TextView auditLabel = tv("审核台", 14, INK, true);
        auditLabel.setPadding(dp(6), 0, dp(2), 0);
        auditFab.addView(auditLabel);
        auditBadge = unreadBadge(1);
        LinearLayout.LayoutParams badgeP = lp(-2, dp(18)); badgeP.setMargins(dp(6), 0, 0, 0); auditBadge.setLayoutParams(badgeP);
        auditFab.addView(auditBadge);
        FrameLayout.LayoutParams fabP = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        fabP.setMargins(0, 0, dp(14), dp(92));
        auditFab.setLayoutParams(fabP);
        auditFab.setVisibility(View.GONE);
        auditFab.setOnClickListener(v -> showAdmin());
        root.addView(auditFab);
        setContentView(root);
        watchKeyboard();
        showTab(0);
        // v116 后台把旧机器人真实姓名式名字改成自然网名、头像换网上真实照片感头像；
        // 没网时保留旧头像，下次启动/进开发者页再换。
        new Thread(() -> {
            try {
                int botCount = db.devBotNicks().size();
                if (botCount == 0) return;
                devEnsureBots(botCount, new java.util.Random(116116L));
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    avatarPathCache.clear(); bitmapCache.clear();
                    if (overlays.isEmpty()) showTab(tab);
                });
            } catch (Exception ignored) {}
        }).start();
        api.refresh(() -> { if (overlays.isEmpty()) showTab(tab); });
    }


    // 键盘升起隐藏底部导航，收起恢复；只在状态变化时切换，不闪烁不留空白
    // v68：API30+ 窗口不 resize，root padding 随 IME insets 动画逐帧走（见字段注释）；
    // API<30 保留旧 adjustResize + 窗口高度检测兜底。
    void applyRootInsetsPadding() {
        if (root == null) return;
        int bottom = Math.max(sysBottomPx, imeInsetPx);
        if (root.getPaddingTop() != sysTopPx || root.getPaddingBottom() != bottom)
            root.setPadding(0, sysTopPx, 0, bottom);
    }
    void applyImeInset(int imeInset) {
        imeInsetPx = imeInset;
        int hidden = Math.max(0, imeInset - sysBottomPx);
        if (hidden > imeHeightPx) imeHeightPx = hidden;
        imeHiddenPx = hidden;
        applyRootInsetsPadding();
        syncPanelSwap();
        syncComposerOpening();
        if (!imeAnimating) {
            // IME 动画结束兜底定格：目标高是估算值时也不悬在半 morph 状态
            if (composerOpening && composerClosingSync && hidden < dp(40)) finishComposerClosingMorph();
            else if (composerOpening && !composerClosingSync && hidden > dp(120)) resetComposerMorphLayout();
            if (hidden > dp(120)) { imeClosingNotified = false; setKeyboardUp(true); }
            else if (hidden < dp(40)) setKeyboardUp(false);
        }
    }
    void watchKeyboard() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            View decor = getWindow().getDecorView();
            decor.setOnApplyWindowInsetsListener((v, insets) -> {
                sysTopPx = insets.getInsets(WindowInsets.Type.statusBars()).top;
                sysBottomPx = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                int ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
                if (imeAnimating) {
                    // 动画期间 apply 收到的是最终值，只校准键盘完全高度，
                    // 位置由 onProgress 逐帧驱动，不能在这里跳到终点闪一下
                    int hiddenFinal = Math.max(0, ime - sysBottomPx);
                    if (hiddenFinal > dp(120)) imeHeightPx = hiddenFinal;
                    applyRootInsetsPadding();
                } else {
                    int hiddenFinal = Math.max(0, ime - sysBottomPx);
                    if (hiddenFinal > dp(120)) imeHeightPx = hiddenFinal;
                    applyImeInset(ime);
                }
                return insets;
            });
            decor.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(
                    WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                @Override public void onPrepare(WindowInsetsAnimation anim) {
                    if ((anim.getTypeMask() & WindowInsets.Type.ime()) != 0) imeAnimating = true;
                }
                @Override public WindowInsetsAnimation.Bounds onStart(WindowInsetsAnimation anim,
                        WindowInsetsAnimation.Bounds bounds) {
                    if ((anim.getTypeMask() & WindowInsets.Type.ime()) != 0) {
                        imeAnimating = true;
                        int lower = bounds.getLowerBound().bottom;
                        int upper = bounds.getUpperBound().bottom;
                        boolean opening = imeInsetPx <= (lower + upper) / 2;
                        if (opening && upper - sysBottomPx > dp(120)) {
                            // 升起第一帧就切状态+藏导航，动画途中不再布局跳变
                            imeClosingNotified = false;
                            setKeyboardUp(true);
                        } else if (!opening && !imeClosingNotified) {
                            // 点键盘向下箭头/切表情：收起第一帧通知展开区收起回底栏
                            imeClosingNotified = true;
                            if (keyboardClosingListener != null) keyboardClosingListener.run();
                        }
                    }
                    return bounds;
                }
                @Override public WindowInsets onProgress(WindowInsets insets,
                        java.util.List<WindowInsetsAnimation> running) {
                    // 布局前同帧驱动 root padding + 面板高度，无一帧滞后重影
                    applyImeInset(insets.getInsets(WindowInsets.Type.ime()).bottom);
                    return insets;
                }
                @Override public void onEnd(WindowInsetsAnimation anim) {
                    if ((anim.getTypeMask() & WindowInsets.Type.ime()) == 0) return;
                    imeAnimating = false;
                    WindowInsets cur = decor.getRootWindowInsets();
                    if (cur != null) applyImeInset(cur.getInsets(WindowInsets.Type.ime()).bottom);
                    finishPanelSwapIfSettled();
                    // 收起结束才恢复导航/切状态，途中不跳
                    if (imeHiddenPx > dp(120)) setKeyboardUp(true);
                    else if (imeHiddenPx < dp(40)) setKeyboardUp(false);
                    syncNavForKeyboard();
                }
            });
            // 监听装上后主动请求一次 insets，保证首帧就拿到状态栏/系统导航高度，
            // 不等键盘等事件才补（否则首屏导航可能贴到系统区）
            decor.post(() -> decor.requestApplyInsets());
            return;
        }
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            int h = root.getHeight(), w = root.getWidth();
            if (h <= 0 || w <= 0) return;
            if (w != rootLastW) { rootLastW = w; rootMaxH = h; rootLastH = h; return; }
            if (h > rootMaxH) rootMaxH = h;
            int hidden = rootMaxH - h;
            imeHiddenPx = hidden;
            if (hidden > dp(120) && h <= rootLastH) imeHeightPx = hidden;
            syncPanelSwap();
            syncComposerOpening();
            if (keyboardUp && h > rootLastH + dp(6) && !imeClosingNotified) {
                imeClosingNotified = true;
                if (keyboardClosingListener != null) keyboardClosingListener.run();
            }
            if (hidden > dp(120)) { imeClosingNotified = false; setKeyboardUp(true); }
            else if (hidden < dp(40)) setKeyboardUp(false);
            rootLastH = h;
        });
    }
    void syncNavForKeyboard() {
        if (navBar == null) return;
        if (overlays.isEmpty()) navBar.setVisibility(keyboardUp ? View.GONE : View.VISIBLE);
        updateAuditFab();
    }
    void setKeyboardUp(boolean up) {
        if (up == keyboardUp) { if (!imeAnimating) syncNavForKeyboard(); return; }
        keyboardUp = up;
        // 升起在动画第一帧藏导航；收起等动画结束（onEnd）再恢复，途中不布局跳变。
        // 详情等层叠页盖住导航时不切换底下导航，避免无谓重排闪一下。
        if (up || !imeAnimating) syncNavForKeyboard();
        if (keyboardListener != null) keyboardListener.run();
    }

    // 小红书式下拉指示：顶部一个小圆环慢速转，藏在内容上方，下拉时露出来。
    // 不用系统 ProgressBar——它的 indeterminate 旋转速度改不了、转得太快显得廉价；
    // 自绘圆环：一圈约 1.5 秒匀速慢转，弧长随下拉进度微微伸展，圆头描边。
    class RefreshSpinner extends View {
        final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        float progress = 0f; // 0~1+，下拉进度（hold 处为 1）
        RefreshSpinner() {
            super(MainActivity.this);
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeWidth(dp(2));
            track.setColor(0x332E9E6B);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeWidth(dp(2));
            arc.setStrokeCap(Paint.Cap.ROUND);
            arc.setColor(GREEN);
        }
        void setProgress(float p) {
            progress = p;
            if (getAlpha() > 0.01f) invalidate();
        }
        @Override public void setAlpha(float a) {
            super.setAlpha(a);
            if (a > 0.01f) invalidate();
        }
        @Override protected void onDraw(Canvas c) {
            if (getAlpha() <= 0.01f) return;
            float inset = dp(3);
            RectF oval = new RectF(inset, inset, getWidth() - inset, getHeight() - inset);
            c.drawArc(oval, 0, 360, false, track);
            // 慢速匀速：一圈 1500ms；下拉越深弧越长（70°→150°），松手刷新时保持长弧
            float t = (android.os.SystemClock.uptimeMillis() % 1500L) / 1500f;
            float start = -90f + t * 360f;
            float sweep = 70f + 80f * Math.max(0f, Math.min(1f, progress));
            c.drawArc(oval, start, sweep, false, arc);
            if (isAttachedToWindow()) postInvalidateOnAnimation();
        }
    }
    RefreshSpinner makeSpinner() { return new RefreshSpinner(); }

    // 表情板块开着时，点板块和底部输入栏以外的空白处就退出板块
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            boolean inComposer = false;
            if (activeComposerPanel != null && activeComposerPanel.getVisibility() == View.VISIBLE
                    && !overlays.isEmpty() && overlays.peek() == activeComposerPage) {
                int[] cl = new int[2]; activeComposerPanel.getLocationOnScreen(cl);
                inComposer = e.getRawY() >= cl[1] && e.getRawY() <= cl[1] + activeComposerPanel.getHeight()
                        && e.getRawX() >= cl[0] && e.getRawX() <= cl[0] + activeComposerPanel.getWidth();
                // 点头像旁评论胶囊/底部说点什么栏是打开/切换输入区，不能先排队关闭再被点击重开（闪烁重叠、像没反应）
                for (View keep : new View[]{activeComposerEntry, activeComposerBottom}) {
                    if (!inComposer && keep != null && keep.isShown()) {
                        int[] kl = new int[2]; keep.getLocationOnScreen(kl);
                        if (e.getRawY() >= kl[1] && e.getRawY() <= kl[1] + keep.getHeight()
                                && e.getRawX() >= kl[0] && e.getRawX() <= kl[0] + keep.getWidth()) inComposer = true;
                    }
                }
                if (!inComposer && e.getRawY() < cl[1] && activeComposerClose != null) {
                    // 点评论区空白处收起展开的输入区（草稿保留）
                    Runnable close = activeComposerClose;
                    new android.os.Handler().post(close);
                }
            }
            for (View panel : new View[]{activeEmojiPanel, activePlusPanel}) {
                if (inComposer) break;
                if (panel != null && panel.getVisibility() == View.VISIBLE) {
                    int[] loc = new int[2];
                    panel.getLocationOnScreen(loc);
                    if (e.getRawY() < loc[1] - dp(72)) {
                        panelOut(panel);
                        if (panel == activeEmojiPanel) activeEmojiPanel = null;
                        if (panel == activePlusPanel) activePlusPanel = null;
                    }
                }
            }
        }
        return super.dispatchTouchEvent(e);
    }

    @Override public void onBackPressed() {
        if (callTransitioning) return; // 变形动画中返回键不重复触发，防小窗/通话页反复闪烁
        if (activeVideoFullscreenClose != null) { activeVideoFullscreenClose.run(); return; }
        if (callActive && callPage != null && !overlays.isEmpty() && overlays.peek() == callPage) { minimizeCall(); return; }
        if (activeEmojiPanel != null && activeEmojiPanel.getVisibility() == View.VISIBLE && activeSheetClose != null) {
            panelOut(activeEmojiPanel); activeEmojiPanel = null; return;
        }
        if (activeSheetClose != null) { Runnable c = activeSheetClose; activeSheetClose = null; c.run(); return; }
        if (multiChatPeer != null && multiChatPage != null && !overlays.isEmpty() && overlays.peek() == multiChatPage) {
            String mp = multiChatPeer; int sy = captureScrolls(multiChatPage).isEmpty() ? -1 : captureScrolls(multiChatPage).get(0)[1];
            multiChatPeer = null; multiSelected.clear(); multiChatPage = null;
            chatRestoreScrollY = sy; chatRefreshNoSlide = true; popOverlay(); showChat(mp); return;
        }
        if (activeComposerPanel != null && activeComposerPanel.getVisibility() == View.VISIBLE
                && !overlays.isEmpty() && overlays.peek() == activeComposerPage && activeComposerClose != null) {
            activeComposerClose.run(); return;
        }
        if (activeEmojiPanel != null && activeEmojiPanel.getVisibility() == View.VISIBLE) { panelOut(activeEmojiPanel); activeEmojiPanel = null; return; }
        if (activePlusPanel != null && activePlusPanel.getVisibility() == View.VISIBLE) { panelOut(activePlusPanel); activePlusPanel = null; return; }
        if (popDetailAnimated()) return;
        if (!overlays.isEmpty()) { View v = overlays.pop(); hideKeyboardIfFocusIn(v); clearComposerRefsIf(v); root.removeView(v); if (overlays.isEmpty()) showTab(tab); }
        else moveTaskToBack(true);
    }
    // 收集页面里所有滚动区的位置（纵向 ScrollView + 横向 HorizontalScrollView，按出现顺序）
    void collectScrollViews(View v, java.util.List<View> out) {
        if (v instanceof ScrollView || v instanceof HorizontalScrollView) out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectScrollViews(g.getChildAt(i), out);
        }
    }
    java.util.List<int[]> captureScrolls(View v) {
        java.util.List<int[]> out = new ArrayList<>();
        if (v == null) return out;
        java.util.List<View> svs = new ArrayList<>();
        collectScrollViews(v, svs);
        for (View sv : svs) out.add(new int[]{sv.getScrollX(), sv.getScrollY()});
        return out;
    }
    // 顶层下面那一页（编辑保存/换头像后重建详情、主页时用）
    java.util.List<int[]> captureUnderTopScrolls() {
        int i = 0;
        for (View v : overlays) { if (i++ == 1) return captureScrolls(v); }
        return new ArrayList<>();
    }
    void restoreScrolls(final View v, final java.util.List<int[]> pos) {
        if (v == null || pos == null || pos.isEmpty()) return;
        final Runnable apply = () -> {
            java.util.List<View> svs = new ArrayList<>();
            collectScrollViews(v, svs);
            for (int i = 0; i < Math.min(svs.size(), pos.size()); i++)
                svs.get(i).scrollTo(pos.get(i)[0], pos.get(i)[1]);
        };
        // 布局完成后再滚回去，避免内容高度没量出来被钳到顶部；post 兜底再补一次
        v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int orr, int ob) {
                view.removeOnLayoutChangeListener(this);
                apply.run();
            }
        });
        v.post(apply);
    }
    void invalidateTabs(int... idx) { for (int i : idx) dirtyTabs.add(i); }
    void invalidateAllTabs() { invalidateTabs(0, 1, 3, 4); }
    // v95 通话小窗全局悬浮（真机测试截图根源）：小窗旧版只是 root 的普通
    // 子 view，最小化后回到消息页还看得见（消息页在 main/content 里、层级
    // 在 root 子 view 之下），但再点进聊天页，pushOverlay 把不透明的聊天页
    // 后加到 root 上层，正好把小窗整块盖没——小窗没被删、计时还在走，
    // 只是被新页面压在下面。微信的小窗是全局悬浮、进任何页面都在最上层。
    // 改法两层保险：①小窗独立挂在 root 上时给它 translationZ 置顶层级
    //（elevation 仍为 0、无阴影，wrap 无背景不投影），绘制顺序恒在所有
    // 页面/弹层/审核台之上，与加入先后无关；②任何新覆盖层加入 root 后
    // 再 bringToFront 一次（变形动画途中则提 morph 容器），触摸也恒在最上。
    // 注意 translationZ 只在小窗独立悬浮时设：变形动画里小窗层在 morph
    // 容器内垫底、通话页在上交叉淡化，resetCallMiniTransform 会清零，
    // 绝不能让它在容器里也置顶盖住通话页。
    void bringCallFloatingToFront() {
        if (root == null) return;
        if (callMorph != null && callMorph.getParent() == root) {
            callMorph.bringToFront();
        } else if (callMini != null && callMini.getParent() == root) {
            callMini.setTranslationZ(dp(24));
            callMini.bringToFront();
        }
    }
    void pushOverlay(View v) {
        overlays.push(v); root.addView(v, new FrameLayout.LayoutParams(-1, -1)); updateAuditFab();
        bringCallFloatingToFront(); // v95 新页面/弹层盖上来后小窗立刻提回最上层
        if (pendingScrolls != null) { restoreScrolls(v, pendingScrolls); pendingScrolls = null; }
    }
    void clearComposerRefsIf(View page) {
        if (activeComposerPage == page) {
            resetComposerMorphLayout();
            activeComposerPanel = null; activeComposerPage = null; activeComposerClose = null;
            activeComposerVoice = null; activeComposerOpen = null; activeComposerEntry = null; activeComposerBottom = null;
            keyboardListener = null; keyboardClosingListener = null;
        }
    }
    void popOverlay() {
        if (!overlays.isEmpty()) {
            View v = overlays.pop(); hideKeyboardIfFocusIn(v); clearComposerRefsIf(v);
            // 程序性移除（删帖/重建详情/编辑保存等）同帧完成：先停掉可能在跑的
            // 滑入动画并复位 transform，绝不让旧页带着位移残留在 root 上重影
            v.animate().cancel(); v.setTranslationX(0); v.setAlpha(1f); v.setLayerType(View.LAYER_TYPE_NONE, null);
            root.removeView(v);
        }
        if (overlays.isEmpty()) showTab(tab); updateAuditFab();
    }
    int pageSlidePx() {
        int w = root != null ? root.getWidth() : 0;
        return w > 0 ? w : getResources().getDisplayMetrics().widthPixels;
    }
    // v97 申诉卡进详情动画根源（真机视频 30fps 逐帧）：旧版 showDetail
    // 直接 pushOverlay，详情页没有任何进场动画，点申诉卡下一帧整页瞬间
    // 切到详情（30fps 抽帧进/退都无中间帧），加上申诉卡按压底色，就是
    // 用户说的动画有问题/闪。改微信式整页从右滑入：入场前同帧预置
    // translationX=整屏宽（首帧不在终点闪现）、全程不透明（不淡入，
    // 不与审核台半透明叠成重影）、300ms 快起慢收、硬件层只缓存这一页
    // 跟着平移不逐帧重绘内容；左缘一条发丝线标出页面边界（落位后贴
    // 屏幕左缘看不见），无阴影无矩形灰板。所有详情入口（卡片/申诉/
    // 举报/转发/申诉中心）同一套；发评论等重建详情走 detailNoSlide 不滑。
    void pushDetailPage(View page) {
        detailPages.add(page);
        if (page instanceof FrameLayout) {
            View edge = new View(this); edge.setBackgroundColor(0xFFE1E8E1);
            ((FrameLayout) page).addView(edge, new FrameLayout.LayoutParams(Math.max(1, dp(1) / 2), -1, Gravity.LEFT));
        }
        if (detailNoSlide) { detailNoSlide = false; pushOverlay(page); return; }
        page.setAlpha(1f);
        page.setTranslationX(pageSlidePx());
        page.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        pushOverlay(page);
        page.animate().translationX(0).setDuration(300)
            .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f))
            .withEndAction(() -> { page.setTranslationX(0); page.setLayerType(View.LAYER_TYPE_NONE, null); })
            .start();
    }
    // 详情页返回滑出（顶栏返回键/系统返回键）：与滑入同一物体反向，
    // 从当前位置（滑入途中点返回也从当前位移接着滑，不跳回终点再滑）
    // 260ms 滑出屏外才移除；滑出途中透明拦截层锁住连点/误点底下审核台，
    // 结束才 showTab/刷审核台角标，底下页面全程不动、不重建、不闪。
    // 非详情页返回 false，走原 popOverlay 同步移除，其余页面动画不变。
    boolean popDetailAnimated() {
        if (overlays.isEmpty() || !detailPages.contains(overlays.peek())) return false;
        if (detailExiting) return true;
        final View v = overlays.pop();
        hideKeyboardIfFocusIn(v); clearComposerRefsIf(v);
        detailExiting = true;
        final View blocker = new View(this);
        blocker.setClickable(true);
        root.addView(blocker, new FrameLayout.LayoutParams(-1, -1));
        bringCallFloatingToFront();
        v.animate().cancel();
        v.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        v.animate().translationX(pageSlidePx()).setDuration(260)
            .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f))
            .withEndAction(() -> {
                root.removeView(v); root.removeView(blocker);
                v.setTranslationX(0); v.setLayerType(View.LAYER_TYPE_NONE, null);
                detailExiting = false;
                if (overlays.isEmpty()) showTab(tab);
                updateAuditFab();
            }).start();
        return true;
    }
    void updateAuditFab() {
        if (auditFab == null) return;
        boolean show = isAdmin() && overlays.isEmpty() && !keyboardUp;
        auditFab.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            int n = db.adminCount();
            auditBadge.setText(n > 99 ? "99+" : "" + n);
            auditBadge.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        }
    }

    void buildNav() {
        navBar.removeAllViews();
        String[] names = {"首页", "帖子", "发布", "消息", "我的"};
        String[] icons = {"home", "chat", null, "bell", "person"};
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            LinearLayout item = col(); item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setClipChildren(false); item.setClipToPadding(false);
            if (i == 2) {
                TextView plus = tv("＋", 24, 0xFFFFFFFF, false); plus.setGravity(Gravity.CENTER);
                GradientDrawable ring = new GradientDrawable(); ring.setShape(GradientDrawable.OVAL); ring.setColor(GREEN); ring.setStroke(dp(4), 0xFFFFFFFF);
                plus.setBackground(ring); plus.setLayoutParams(lp(dp(50), dp(50)));
                item.addView(plus);
                TextView lab = tv(names[i], 11, SUB, false); lab.setGravity(Gravity.CENTER); lab.setPadding(0, dp(1), 0, 0);
                item.addView(lab);
                item.setPadding(0, 0, 0, 0);
                LinearLayout.LayoutParams p = lp(0, -2); p.weight = 1; p.setMargins(0, dp(-14), 0, 0); item.setLayoutParams(p);
            } else {
                FrameLayout iconBox = new FrameLayout(this);
                iconBox.setClipChildren(false); iconBox.setClipToPadding(false);
                IconView iv = new IconView(this, icons[i], tab == i ? GREEN : 0xFF5F6F65);
                FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER);
                iconBox.addView(iv, ip);
                if (i == 3 && loggedIn()) {
                    int unread = totalUnreadFor(me());
                    if (unread > 0) {
                        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, dp(18), Gravity.TOP | Gravity.END);
                        bp.setMargins(0, -dp(3), dp(1), 0);
                        iconBox.addView(unreadBadge(unread), bp);
                    }
                }
                iconBox.setLayoutParams(lp(dp(52), dp(32)));
                item.addView(iconBox);
                TextView lab = tv(names[i], 11, tab == i ? GREEN : SUB, tab == i);
                lab.setGravity(Gravity.CENTER); lab.setPadding(0, dp(1), 0, 0);
                item.addView(lab);
                if (tab == i) item.setBackground(round(LIGHT, 18));
                item.setPadding(dp(2), dp(4), dp(2), dp(4));
                LinearLayout.LayoutParams p = lp(0, -2); p.weight = 1; p.setMargins(dp(5), dp(2), dp(5), dp(2)); item.setLayoutParams(p);
            }
            item.setOnClickListener(v -> {
                if (idx == 2) { if (loggedIn()) showPublish(); else showLogin(); return; }
                if (tab != idx) vibrate(); tab = idx; boardFilter = null; showTab(tab);
            });
            navBar.addView(item);
        }
    }

    void showTab(int i) {
        tab = i; buildNav(); content.removeAllViews(); updateAuditFab();
        navBar.setVisibility(keyboardUp ? View.GONE : View.VISIBLE);
        View cached = tabViews.get(i);
        if (cached != null && !dirtyTabs.contains(i)) {
            // 底下页面没销毁，直接拿回来：滚动位置、分段、展开状态都还在原地
            content.addView(cached);
            return;
        }
        // 数据变了才重建，重建后恢复原来的滚动位置，不回顶
        java.util.List<int[]> pos = captureScrolls(cached);
        View fresh = null;
        if (i == 0) fresh = homeView();
        else if (i == 1) fresh = momentsView();
        else if (i == 3) fresh = messagesView();
        else if (i == 4) fresh = mineView();
        if (fresh != null) {
            tabViews.put(i, fresh);
            dirtyTabs.remove(i);
            content.addView(fresh);
            restoreScrolls(fresh, pos);
        }
    }

    ScrollView scroll(View inner) { ScrollView s = new ScrollView(this); s.setFillViewport(true); s.setVerticalScrollBarEnabled(false); s.setHorizontalScrollBarEnabled(false); s.addView(inner); return s; } // 全论坛上下滑动不出现滚动条

    void refreshTab(int idx) { refreshTab(idx, null); }

    // 点关注/推荐等刷新：不整页变淡、不出胶囊，数据回来直接更新（轻微淡入）
    void refreshTab(int idx, Runnable after) {
        if (refreshing) { if (after != null) after.run(); return; }
        refreshing = true;
        vibrate();
        api.refresh(() -> {
            refreshing = false;
            if (overlays.isEmpty()) { invalidateTabs(idx); showTab(idx); }
            if (after != null) after.run();
        });
    }

    interface RefreshAction { void run(Runnable done); }

    // 下拉刷新（小红书式）：内容跟手下移，顶部只露一个小圆环转圈；
    // 只有手指落下时已在最顶部、再往下拉才触发；不在顶部下拉是正常滚动，滚到顶不顺势触发。
    // 根源修复（v61，真机视频）：旧版平移的是 ScrollView 本身（整块视口 translationY），
    // 松手刷新又在平移动画进行中同步 removeAllViews 重建信息流，硬件层缓存的旧帧与
    // 新布局同屏叠加，就是重影叠字；帖子页点关注/推荐还把 feedBox 透明度打到 0.35
    // 再淡入，整页发灰。现改用 ScrollView 顶部内边距撑开下拉空隙（视口不动、不平移、
    // 不建硬件层），刷新重建只换内容不带任何透明度动画，新旧帧不再叠加。
    View pullScroll(View inner, RefreshAction onRefresh) {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setBackgroundColor(BG);
        wrap.setClipChildren(true);
        // 根源修复（v59）：主页/帖子页把本容器 addView 进 content 时没给 LayoutParams，
        // LinearLayout 默认高度 WRAP_CONTENT，容器只占卡片那一截高度；卡片下面大片
        // 空白其实在容器外面（content 的背景），手指落在空白处事件根本进不了
        // ScrollView，所以空白区下滑拉不动、只有落在卡片上才能拉。现容器撑满
        // 父布局剩余高度（weight=1），空白区也归下拉刷新管。分类页随后会用
        // 同样的 weight 参数覆盖，不受影响。
        LinearLayout.LayoutParams wrapP = lp(-1, 0); wrapP.weight = 1;
        wrap.setLayoutParams(wrapP);
        // 内容本身接住落点：空白处（无卡片/按钮）按下也有触摸目标，
        // ScrollView 的 onInterceptTouchEvent 才能收到后续 MOVE 并接管下拉；
        // 子控件（卡片、搜索框、胶囊）点击不受影响，正常上下滚动照样拦截滚动。
        inner.setClickable(true);
        RefreshSpinner spin = makeSpinner();
        spin.setAlpha(0f);
        // 根源修复（v58）：旧版转圈固定在顶部 12~38dp，正好和「关注/推荐」标题的
        // 静止位置同一条带；回弹时转圈淡出（160ms）与内容上升（260ms）是两个独立
        // 动画、不同步，标题上升穿过还没淡完的转圈，弧线就压在字上重影叠字。
        // 现在转圈位置/透明度只由当前下拉距离一个量决定：永远居中在拉开的空隙里，
        // 空隙变小它同步变淡上移，任何一帧都不与标题/卡片重叠；回弹动画每帧同步。
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        wrap.addView(spin, sp);
        final float[] startY = {0}, startX = {0}, basePull = {0}, pullNow = {0};
        final android.animation.ValueAnimator[] pullAnim = {null};
        final boolean[] canPull = {false}, pulling = {false}, busy = {false};
        final int threshold = dp(56), hold = dp(50);
        // 根源修复：旧版把手势挂在 ScrollView 的 OnTouchListener 上，手指落在卡片/按钮等
        // 子控件上时事件被子控件吃掉、ScrollView 在顶部下拉时又不拦截，监听器根本收不到
        // MOVE，所以主页/帖子页拉不动、也不刷新。改成自定义 ScrollView 在
        // onInterceptTouchEvent 里判断：落下时已在最顶部且明确往下拉（超过触摸阈值、
        // 纵向为主）就拦截接管（子控件收到 CANCEL 不误点）；往上滑/不在顶部/横向为主
        // 一律交回 ScrollView 正常滚动，不抢手势。跟手 1:0.55 阻尼。
        ScrollView sv = new ScrollView(this) {
            // 唯一同步点：顶部内边距、转圈位置/透明度/弧长全部由 pull 推导，不再各自动画；
            // 转圈是自绘慢速圆环（见 RefreshSpinner），不再叠加 setRotation 与之打架
            void syncPull(float pull) {
                pullNow[0] = pull;
                // v97 多帖下拉：旧版每帧 setPadding 撑空隙，padding 变化触发
                // ScrollView 对整棵内层（全部帖子卡）重新 measure/layout，
                // 帖子越多每帧越重，下拉跟手/回弹就卡顿掉帧、转圈一顿一顿。
                // 改只平移内层一个 transform（不碰布局、不重排任何卡片），
                // 空隙/转圈位置仍由 pull 一个量推导；视口裁切不变，底部露出
                // 的是 wrap 同色背景。刷新重建信息流仍在 hold 停留期只做一次，
                // 内层位移保持 hold 不变，新旧内容不叠加、不带透明度。
                inner.setTranslationY(pull);
                spin.setTranslationY((pull - dp(26)) / 2f);
                spin.setAlpha(Math.max(0f, Math.min(1f, pull / hold)));
                spin.setProgress(pull / hold);
            }
            void stopPullAnim() {
                if (pullAnim[0] != null) { pullAnim[0].cancel(); pullAnim[0] = null; }
            }
            void animatePullTo(float target, long dur) {
                stopPullAnim();
                android.animation.ValueAnimator a =
                    android.animation.ValueAnimator.ofFloat(pullNow[0], target);
                a.setDuration(dur);
                // 小红书式回弹：先快后缓的 easeOutQuint 感，落点不生硬、不弹跳过头
                a.setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f));
                a.addUpdateListener(v -> syncPull((Float) v.getAnimatedValue()));
                pullAnim[0] = a;
                a.start();
            }
            void resetPull() {
                stopPullAnim(); spin.animate().cancel();
                busy[0] = false; pulling[0] = false; canPull[0] = false;
                syncPull(0f);
            }
            {
                // 程序触发入口（再点当前选中的关注/推荐用，v67/v73）：与下拉松手走同一套刷新动画
                wrap.setTag((Runnable) () -> startProgrammaticRefresh());
                // 切 tab 时缓存页被摘下：立刻复位，回来不带位移/转圈残影
                addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
                    public void onViewAttachedToWindow(View v) {}
                    public void onViewDetachedFromWindow(View v) { resetPull(); }
                });
            }
            void recordDown(MotionEvent e) {
                startY[0] = e.getRawY(); startX[0] = e.getRawX();
                canPull[0] = getScrollY() == 0; pulling[0] = false;
                basePull[0] = pullNow[0];
                // 重新抓取时停掉回弹动画，避免旧动画继续改内边距与跟手打架闪烁
                stopPullAnim(); spin.animate().cancel();
                syncPull(basePull[0]);
            }
            boolean wantsPull(MotionEvent e) {
                if (!canPull[0] || getScrollY() != 0) return false;
                float dy = e.getRawY() - startY[0];
                float dx = e.getRawX() - startX[0];
                if (dy < -dp(6) || Math.abs(dx) > dp(10) && Math.abs(dx) > dy) { canPull[0] = false; return false; }
                return dy > dp(6) && dy > Math.abs(dx);
            }
            void updatePull(MotionEvent e) {
                // 小红书式跟手阻尼：拉得越深阻力越大（指数渐近上限），
                // 不是线性 1:0.55 拉到底突然停住；浅拉时接近 1:0.55 跟手。
                float dy = e.getRawY() - startY[0];
                float cap = dp(92);
                float base = Math.max(0f, Math.min(cap * 0.99f, basePull[0]));
                float raw0 = (float) (-cap * Math.log(1f - base / cap));
                float raw = Math.max(0f, raw0 + dy * 0.55f);
                float pull = (float) (cap * (1f - Math.exp(-raw / cap)));
                syncPull(pull);
            }
            // 刷新执行（下拉松手与再点当前标签共用同一套，v67/v73）：
            // 内容下移撑开空隙、圆环居中在空隙里慢转、停留最少 620ms、easeOutQuint 回弹。
            // 原地刷新数据（不重建整页），回调只认第一次、抛错也收尾，绝不卡在转圈/下移状态。
            void runRefresh() {
                final long t0 = System.currentTimeMillis();
                final boolean[] doneOnce = {false};
                Runnable done = () -> {
                    if (doneOnce[0]) return;
                    doneOnce[0] = true;
                    long wait = Math.max(0, 620 - (System.currentTimeMillis() - t0));
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                        busy[0] = false;
                        // 已切走（缓存页被摘下）就直接复位，不在离屏页上再启动画，
                        // 免得回来时页面还带着位移和转圈压在标题/卡片上
                        if (!isAttachedToWindow()) { resetPull(); return; }
                        animatePullTo(0f, 340);
                    }, wait);
                };
                try { onRefresh.run(done); } catch (Exception ex) { done.run(); }
            }
            void finishPull() {
                float pull = pullNow[0];
                pulling[0] = false; canPull[0] = false;
                if (pull >= threshold * 0.55f) {
                    busy[0] = true;
                    animatePullTo(hold, 240);
                    runRefresh();
                } else {
                    animatePullTo(0f, 320);
                }
            }
            // 再点当前选中的关注/推荐程序触发刷新：动画与下拉刷新一模一样——
            // 同一个 syncPull 推导内边距/圆环位置透明度弧长、同一个 hold 高度、
            // 同样的 240ms 缓停、620ms 最少停留、340ms 回弹，不再另起悬浮转圈/淡入。
            void startProgrammaticRefresh() {
                if (busy[0]) {
                    // 已在刷新动画中连点：不重启动画（防闪烁），但内容按最新选择立刻重查
                    try { onRefresh.run(() -> {}); } catch (Exception ignored) {}
                    return;
                }
                busy[0] = true; pulling[0] = false; canPull[0] = false;
                Runnable begin = () -> {
                    if (!isAttachedToWindow()) {
                        // 已切走：仍把内容按最新选择刷好，回来看到的是新内容，动画直接复位
                        try { onRefresh.run(() -> {}); } catch (Exception ignored) {}
                        resetPull();
                        return;
                    }
                    scrollTo(0, 0);
                    animatePullTo(hold, 240);
                    runRefresh();
                };
                if (getScrollY() != 0) {
                    // 不在顶部先顺滑回顶部，再走下拉刷新动画（空隙只在顶部看得见）
                    smoothScrollTo(0, 0);
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(begin, 300);
                } else {
                    begin.run();
                }
            }
            @Override public boolean onInterceptTouchEvent(MotionEvent e) {
                // 刷新动画中不拦截落点：点另一标签切换、再点当前标签仍能送达
                // （切换只换内容，再点当前走 busy 分支只重查不重启动画）；
                // 滚动移动仍由 onTouchEvent 的 busy 锁住
                if (busy[0]) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: recordDown(e); break;
                    case MotionEvent.ACTION_MOVE:
                        if (wantsPull(e)) { pulling[0] = true; updatePull(e); return true; }
                        break;
                }
                return super.onInterceptTouchEvent(e);
            }
            @Override public boolean onTouchEvent(MotionEvent e) {
                if (busy[0]) return true;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        // 落在空白处（无子控件接管）时拦截回调可能不走，这里同样记录起点，
                        // 并明确接住这次手势，保证后续 MOVE 还能送到这里判断下拉
                        if (!pulling[0]) recordDown(e);
                        super.onTouchEvent(e);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!pulling[0] && wantsPull(e)) pulling[0] = true;
                        if (pulling[0]) { updatePull(e); return true; }
                        break;
                    case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                        if (pulling[0]) { finishPull(); return true; }
                        canPull[0] = false;
                        break;
                }
                return super.onTouchEvent(e);
            }
        };
        sv.setFillViewport(true);
        // 视口透明：下拉空隙露出 wrap 背景和转圈，内容页自身背景只盖内容区
        sv.setBackgroundColor(0x00000000);
        sv.setClipToPadding(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // 全论坛不出现滚动条（下拉时竖条还会压在卡片边上）
        sv.setVerticalScrollBarEnabled(false); sv.setHorizontalScrollBarEnabled(false);
        sv.addView(inner);
        wrap.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        return wrap;
    }

    // v99 三处搜索共用：搜索框（白胶囊+放大镜+清除叉）、按名字/备注/ID 找用户、
    // 用户卡片、搜索结果（用户卡片在上、帖子在下）。消息/帖子/首页同一套，
    // 改一处三处一起对，不再各写一份。
    LinearLayout searchBar(String hint, String initial, java.util.function.Consumer<String> onChange) {
        LinearLayout box = row();
        box.setBackground(roundStroke(CARD, 0xFFE1E8E1, 24));
        box.setPadding(dp(16), dp(4), dp(8), dp(4));
        IconView si = new IconView(this, "search", SUB); si.setLayoutParams(lp(dp(20), dp(20))); box.addView(si);
        EditText search = new EditText(this);
        search.setHint(hint); search.setTextSize(15); search.setTextColor(INK);
        search.setHintTextColor(0xFF9AA79E); search.setBackground(null); search.setSingleLine(true);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setPadding(dp(8), dp(9), 0, dp(9)); search.setText(initial);
        if (initial != null && !initial.isEmpty()) search.setSelection(initial.length());
        LinearLayout.LayoutParams sep = lp(0, -2); sep.weight = 1; search.setLayoutParams(sep);
        box.addView(search);
        TextView clear = tv("\u2715", 14, SUB, false);
        clear.setGravity(Gravity.CENTER); clear.setLayoutParams(lp(dp(32), dp(32)));
        clear.setVisibility(initial == null || initial.isEmpty() ? View.GONE : View.VISIBLE);
        clear.setOnClickListener(v -> search.setText(""));
        box.addView(clear);
        box.setLayoutParams(lp(-1, dp(46)));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence cs, int a, int b, int c) {}
            public void onTextChanged(CharSequence cs, int a, int b, int c) {
                clear.setVisibility(cs.toString().trim().isEmpty() ? View.GONE : View.VISIBLE);
                onChange.accept(cs.toString().trim());
            }
            public void afterTextChanged(Editable e) {}
        });
        return box;
    }

    // 按好友名字（昵称/备注名）或 ID 找账号：精确 ID/名字排最前，其次开头匹配，再其次包含
    List<String> searchUsers(String q, boolean includeSelf) {
        List<String> out = new ArrayList<>();
        if (q == null || q.trim().isEmpty()) return out;
        String needle = q.trim().toLowerCase(java.util.Locale.ROOT);
        java.util.LinkedHashSet<String> cand = new java.util.LinkedHashSet<>(db.mentionCandidates(me()));
        for (Post post : db.posts(null, "", null)) if (post.author != null) cand.add(post.author);
        if (includeSelf && loggedIn()) cand.add(me());
        cand.remove("");
        if (!includeSelf) cand.remove(me());
        java.util.Map<String, Integer> score = new java.util.HashMap<>();
        for (String name : cand) {
            String uid = db.profile(name)[2];
            String[] keys = {name, displayName(name), remarkOf(name), uid};
            int best = -1;
            for (String k : keys) {
                if (k == null || k.isEmpty()) continue;
                String lk = k.toLowerCase(java.util.Locale.ROOT);
                int sc = lk.equals(needle) ? 0 : lk.startsWith(needle) ? 1 : lk.contains(needle) ? 2 : -1;
                if (sc >= 0 && (best < 0 || sc < best)) best = sc;
            }
            if (best >= 0) { score.put(name, best); out.add(name); }
        }
        java.util.Collections.sort(out, (a, b) -> {
            int d = Integer.compare(score.get(a), score.get(b));
            return d != 0 ? d : a.compareTo(b);
        });
        return out;
    }

    // 搜索到的用户卡片：头像+名字+昵称/ID+简介，点卡片任意区域进主页；
    // 消息页搜索加好友时右边带关注胶囊（关注体系就是加好友，互关后可继续私信），
    // 点胶囊只关注/取消，不误进主页。首页/帖子页不带胶囊，整卡都能点。
    View userSearchCard(String name, boolean showFollow) {
        String[] prof = db.profile(name);
        LinearLayout card = row();
        card.setBackground(softCard(16)); card.setElevation(0);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams cp = lp(-1, -2); cp.setMargins(0, 0, 0, dp(10)); card.setLayoutParams(cp);
        card.addView(avatar(name, 48));
        LinearLayout info = col(); info.setPadding(dp(12), 0, dp(8), 0);
        TextView nm = tv(displayName(name), 16, INK, true);
        nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(nm);
        String sub = displayName(name).equals(name) ? "ID: " + prof[2]
            : "昵称：" + name + " \u00b7 ID: " + prof[2];
        TextView subTv = tv(sub, 13, SUB, false);
        subTv.setSingleLine(true); subTv.setEllipsize(TextUtils.TruncateAt.END);
        subTv.setPadding(0, dp(2), 0, 0);
        info.addView(subTv);
        if (prof[3] != null && !prof[3].trim().isEmpty()) {
            TextView bio = tv(prof[3].trim(), 13, SUB, false);
            bio.setSingleLine(true); bio.setEllipsize(TextUtils.TruncateAt.END);
            bio.setPadding(0, dp(2), 0, 0);
            info.addView(bio);
        }
        LinearLayout.LayoutParams ip = lp(0, -2); ip.weight = 1; info.setLayoutParams(ip);
        card.addView(info);
        if (name.equals(me())) {
            TextView mePill = tv("我", 12, GREEN, true);
            mePill.setBackground(round(LIGHT, 12)); mePill.setPadding(dp(9), dp(4), dp(9), dp(4));
            card.addView(mePill);
        } else if (showFollow) {
            final boolean[] fol = {db.isFollowing(me(), name)};
            TextView pill = tv("", 13, 0xFFFFFFFF, true);
            pill.setGravity(Gravity.CENTER); pill.setPadding(dp(16), dp(7), dp(16), dp(7));
            Runnable style = () -> {
                boolean fm = db.isFollowing(name, me());
                pill.setText(fol[0] ? (fm ? "互关" : "已关注") : (fm ? "回关" : "关注"));
                pill.setTextColor(fol[0] ? GREEN : 0xFFFFFFFF);
                pill.setBackground(round(fol[0] ? LIGHT : GREEN, 16));
            };
            style.run();
            pill.setOnClickListener(v -> {
                if (!loggedIn()) { showLogin(); return; }
                db.toggleFollow(me(), name); fol[0] = !fol[0];
                style.run(); bounce(pill);
                toast(fol[0] ? "已关注 " + displayName(name) : "已取消关注");
                invalidateTabs(1, 3, 4);
            });
            card.addView(pill);
        } else {
            card.addView(tv("\u203a", 20, SUB, false));
        }
        card.setOnClickListener(v -> showProfile(name));
        return card;
    }

    // 搜索结果：匹配到的用户卡片在上，卡片底下是这个用户发布的全部帖子；
    // 关键词命中的帖子（标题/正文/标签/地点/板块/作者/作者ID）一并合并去重。
    View searchResultsView(String q) {
        LinearLayout wrap = col();
        List<String> users = searchUsers(q, true);
        java.util.LinkedHashMap<Long, Post> merged = new java.util.LinkedHashMap<>();
        for (String u : users)
            for (Post post : db.profilePosts(u, 0, u.equals(me()))) merged.put(post.id, post);
        for (Post post : db.posts(null, q, null)) merged.put(post.id, post);
        List<Post> posts = new ArrayList<>(merged.values());
        java.util.Collections.sort(posts, (a, b) -> a.pinned != b.pinned
            ? Boolean.compare(b.pinned, a.pinned) : Long.compare(b.id, a.id));
        if (!users.isEmpty()) {
            TextView lab = tv("用户", 15, INK, true); lab.setPadding(0, dp(2), 0, dp(10));
            wrap.addView(lab);
            for (String u : users) wrap.addView(userSearchCard(u, false));
        }
        if (!posts.isEmpty()) {
            if (!users.isEmpty()) {
                TextView lab = tv("帖子", 15, INK, true); lab.setPadding(0, dp(4), 0, dp(10));
                wrap.addView(lab);
            }
            wrap.addView(postWaterfall(posts));
        }
        if (users.isEmpty() && posts.isEmpty()) {
            TextView e = tv("没有找到相关用户或帖子", 15, SUB, false);
            e.setGravity(Gravity.CENTER); e.setPadding(0, dp(40), 0, dp(40));
            wrap.addView(e);
        } else if (!users.isEmpty() && posts.isEmpty()) {
            TextView e = tv("还没有发布帖子", 14, SUB, false);
            e.setGravity(Gravity.CENTER); e.setPadding(0, dp(16), 0, dp(30));
            wrap.addView(e);
        }
        return wrap;
    }

    View homeView() {
        LinearLayout page = col(); page.setBackgroundColor(BG); page.setPadding(dp(16), dp(12), dp(16), dp(28));
        LinearLayout titleRow = row(); titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = tv("校园论坛", 27, INK, true);
        LinearLayout.LayoutParams tp = lp(0, -2); tp.weight = 1; title.setLayoutParams(tp); titleRow.addView(title);
        TextView beta = tv("宿舍 Beta", 13, 0xFFB7791F, true);
        beta.setPadding(dp(12), dp(5), dp(12), dp(5)); beta.setBackground(round(0xFFFCE9C9, 20));
        titleRow.addView(beta); page.addView(titleRow);
        String[] icons = {"tag", "search", "mega", "heart"};
        String[] countFmt = {"%d 件在售", "%d 条在寻找", "%d 条待认领", "%d 条求助等你帮忙"};
        for (int r = 0; r < 2; r++) {
            LinearLayout line = row(); line.setGravity(Gravity.TOP);
            for (int c = 0; c < 2; c++) {
                int i = r * 2 + c;
                LinearLayout card = col(); card.setPadding(dp(15), dp(14), dp(13), dp(14)); card.setClipChildren(false); card.setClipToPadding(false);
                card.setBackground(grad(BOARD_GRAD[i][0], BOARD_GRAD[i][1], 20));
                IconView iv = new IconView(this, icons[i], 0xFFFFFFFF);
                iv.setLayoutParams(lp(dp(26), dp(26))); card.addView(iv);
                TextView bt = tv(BOARDS[i], 19, 0xFFFFFFFF, true); bt.setPadding(0, dp(8), 0, dp(1));
                bt.setIncludeFontPadding(true); card.addView(bt);
                TextView cnt = tv(String.format(countFmt[i], db.countKind(BOARDS[i])), 13, 0xF2FFFFFF, false);
                cnt.setIncludeFontPadding(true); cnt.setLineSpacing(dp(2), 1f); cnt.setPadding(0, dp(1), 0, dp(2));
                card.addView(cnt);
                LinearLayout.LayoutParams p = lp(0, dp(118)); p.weight = 1;
                p.setMargins(dp(c == 0 ? 0 : 6), dp(r == 0 ? 14 : 10), dp(c == 0 ? 6 : 0), 0);
                card.setLayoutParams(p);
                card.setOnClickListener(v -> showCategory(BOARDS[i]));
                line.addView(card);
            }
            page.addView(line);
        }
        LinearLayout feedBox = col();
        // v99 首页搜名字/ID：先出对应用户卡片（点任意区域进主页），
        // 卡片底下是该用户全部帖子；搜关键词出对应内容。清空恢复信息流。
        Runnable render = () -> {
            feedBox.removeAllViews();
            feedBox.addView(query.isEmpty() ? feedView(null, "", false) : searchResultsView(query));
        };
        LinearLayout searchBox = searchBar("搜关键词、名字或 ID", query, q -> { query = q; render.run(); });
        LinearLayout.LayoutParams sp = lp(-1, dp(46)); sp.setMargins(0, dp(12), 0, dp(12)); searchBox.setLayoutParams(sp);
        page.addView(searchBox);
        page.addView(feedBox);
        render.run();
        return pullScroll(page, done -> { render.run(); done.run(); });
    }

    View topBarCentered(String title) {
        FrameLayout bar = new FrameLayout(this); bar.setBackgroundColor(BG);
        bar.addView(backBtn(), new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.LEFT | Gravity.CENTER_VERTICAL));
        TextView t = tv(title, 17, INK, true); t.setGravity(Gravity.CENTER);
        bar.addView(t, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        // 右侧等宽占位，保证标题真正居中
        View spacer = new View(this);
        bar.addView(spacer, new FrameLayout.LayoutParams(dp(38), dp(1), Gravity.RIGHT | Gravity.CENTER_VERTICAL));
        bar.setPadding(dp(6), dp(4), dp(6), dp(4));
        return bar;
    }

    void showCategory(String board) {
        LinearLayout page = col(); page.setBackgroundColor(BG);
        page.addView(topBarCentered(board));
        LinearLayout body = col(); body.setPadding(dp(16), dp(12), dp(16), dp(28));
        LinearLayout seg = row(); seg.setPadding(0, 0, 0, dp(12));
        for (String b : BOARDS) {
            TextView c = chip(b, b.equals(board));
            c.setTextSize(13); c.setPadding(dp(11), dp(7), dp(11), dp(7));
            LinearLayout.LayoutParams cp = lp(-2, -2); cp.setMargins(0, 0, dp(7), 0); c.setLayoutParams(cp);
            c.setOnClickListener(v -> {
                if (b.equals(board)) return;
                if (!overlays.isEmpty()) root.removeView(overlays.pop());
                showCategory(b);
            });
            seg.addView(c);
        }
        body.addView(seg);
        LinearLayout feedBox = col(); body.addView(feedBox);
        Runnable render = () -> { feedBox.removeAllViews(); feedBox.addView(feedView(board, "", false)); };
        render.run();
        // 分类页同样支持下拉刷新（顶部下拉接管、原地重建信息流，不回顶错乱）
        View sv = pullScroll(body, done -> { render.run(); done.run(); });
        LinearLayout.LayoutParams svp = lp(-1, 0); svp.weight = 1; sv.setLayoutParams(svp);
        page.addView(sv);
        pushOverlay(page);
    }

    void styleSegTab(TextView t, boolean sel) {
        t.setTextColor(sel ? INK : SUB);
        t.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        if (sel) {
            android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{round(GREEN, 2)});
            ld.setLayerInset(0, dp(18), dp(41), dp(18), 0);
            t.setBackground(ld);
        } else t.setBackground(null);
    }

    TextView segTab(String s, boolean sel) {
        TextView t = tv(s, 17, sel ? INK : SUB, sel);
        // 点击区放大（v64）：旧版只有约 36dp 见方，点偏了像没反应
        t.setGravity(Gravity.CENTER); t.setPadding(dp(16), dp(10), dp(16), dp(12));
        t.setMinWidth(dp(72));
        styleSegTab(t, sel);
        return t;
    }

    View momentsView() {
        LinearLayout page = col(); page.setBackgroundColor(BG); page.setPadding(dp(16), dp(14), dp(16), dp(28));
        LinearLayout seg = row(); seg.setGravity(Gravity.CENTER); seg.setPadding(0, 0, 0, dp(14));
        TextView a = segTab("关注", followingOnly), b = segTab("推荐", !followingOnly);
        LinearLayout.LayoutParams ap2 = lp(-2, -2); ap2.setMargins(0, 0, dp(14), 0); a.setLayoutParams(ap2);
        seg.addView(a); seg.addView(b); page.addView(seg);
        LinearLayout feedBox = col();
        // v99 帖子页搜索框：搜关键词出对应内容，搜用户名/ID 出对应用户卡片
        // 和该用户全部帖子；清空恢复关注/推荐信息流。
        Runnable renderFeed = () -> {
            feedBox.removeAllViews();
            feedBox.addView(postsQuery.isEmpty() ? feedView("帖子", "", followingOnly)
                                                 : searchResultsView(postsQuery));
        };
        LinearLayout postsSearch = searchBar("搜关键词、用户名或 ID", postsQuery,
            q -> { postsQuery = q; renderFeed.run(); });
        LinearLayout.LayoutParams psp = lp(-1, dp(46)); psp.setMargins(0, 0, 0, dp(12));
        postsSearch.setLayoutParams(psp);
        page.addView(postsSearch);
        page.addView(feedBox);
        renderFeed.run();
        // 下拉与再点当前标签共用同一刷新：立刻按当前选择出内容，数据回来再重查一遍
        View pull = pullScroll(page, done -> {
            // v97 多帖下拉：旧版立刻重建一遍、api.refresh 回调（60ms 后）
            // 再原样重建一遍，多帖时整列卡片连建两次，下拉停留期卡顿闪烁。
            // 改数据回来只重建一次（本地数据即最新，60ms 后出新内容，
            // 转圈 hold 停留盖住这段时间，观感仍是下拉刷新）。
            api.refresh(() -> { renderFeed.run(); done.run(); });
        });
        // v73 关注/推荐切换与刷新分开（测试反馈）：处于关注界面点「推荐」
        // 先只是切换到推荐页面、再点一次「推荐」才刷新新内容；处于推荐
        // 界面点「关注」同理，先切换、再点才刷新。切换那一下立刻换内容
        // （按新选择查本地信息流），不出下拉刷新动画、也不发 api.refresh；
        // 只有点当前已选中的标签才走 pullScroll 程序触发入口，动画和下拉
        // 刷新一模一样（内容下移撑开空隙、顶部小圆环居中慢转、停留、回弹），
        // 不在顶部时先顺滑回顶部再刷新。
        java.util.function.Consumer<Boolean> pick = follow -> {
            if (!postsQuery.isEmpty()) {
                postsQuery = "";
                EditText se = (EditText) postsSearch.getChildAt(1);
                se.setText(""); // 触发搜索框监听，恢复关注/推荐信息流
            }
            boolean alreadyCurrent = follow == followingOnly;
            followingOnly = follow;
            styleSegTab(a, follow); styleSegTab(b, !follow);
            TextView tapped = follow ? a : b;
            tapped.animate().cancel();
            tapped.setScaleX(0.92f); tapped.setScaleY(0.92f);
            tapped.animate().scaleX(1f).scaleY(1f).setDuration(220)
                .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
            vibrate();
            if (!alreadyCurrent) {
                // 切换：只换页面内容，不刷新、不出转圈动画
                renderFeed.run();
                return;
            }
            // 再点当前选中：刷新新内容，动画与下拉刷新一致
            Object trigger = pull.getTag();
            if (trigger instanceof Runnable) ((Runnable) trigger).run();
            else renderFeed.run();
        };
        a.setOnClickListener(v -> pick.accept(true));
        b.setOnClickListener(v -> pick.accept(false));
        return pull;
    }

    View feedView(String kind, String q, boolean following) {
        List<Post> posts = db.posts(kind, q, following ? me() : null);
        LinearLayout wrap = col();
        if (posts.isEmpty()) { TextView e = tv("还没有帖子", 15, SUB, false); e.setGravity(Gravity.CENTER); e.setPadding(0, dp(40), 0, dp(40)); wrap.addView(e); return wrap; }
        wrap.addView(postWaterfall(posts));
        return wrap;
    }

    // 卡片右下点赞：爱心图标+数字，可直接点（不进详情），同帧变色弹跳、数字增减
    View cardLike(Post p) {
        final boolean[] liked = {p.liked};
        final int[] n = {p.likes};
        LinearLayout box = row(); box.setGravity(Gravity.CENTER_VERTICAL);
        // v81 根源：卡片底行固定32dp、上下padding占12dp，只剩20dp；
        // 旧点赞框又加上下各6dp padding，爱心/数字被压到约8dp高，
        // 上下被削得像画符。点赞框不再占垂直padding，整行20dp完整放下
        // 17dp爱心与12sp数字；不裁子控件，点赞弹跳也不被切。
        box.setPadding(dp(8), 0, dp(2), 0);
        box.setClipChildren(false); box.setClipToPadding(false);
        box.setLayoutParams(lp(-2, dp(20)));
        IconView heart = new IconView(this, "heart", liked[0] ? RED : SUB);
        heart.setState(liked[0] ? RED : SUB, liked[0]);
        heart.setLayoutParams(lp(dp(17), dp(17)));
        box.addView(heart);
        TextView num = tv(fmtCount(n[0]), 12, liked[0] ? RED : SUB, false);
        num.setSingleLine(true); num.setIncludeFontPadding(false);
        num.setGravity(Gravity.CENTER_VERTICAL); num.setPadding(dp(3), 0, 0, 0);
        box.addView(num);
        box.setTag(new Object[]{p.id, heart, num, liked, n});
        box.setOnClickListener(v -> {
            if (!loggedIn()) { showLogin(); return; }
            db.toggleLike(p.id, me());
            liked[0] = !liked[0]; n[0] += liked[0] ? 1 : -1;
            p.liked = liked[0]; p.likes = n[0];
            heart.setState(liked[0] ? RED : SUB, liked[0]);
            num.setText(fmtCount(n[0])); num.setTextColor(liked[0] ? RED : SUB);
            bounce(heart);
            syncCardLikes(p.id, liked[0], n[0]);
            invalidateTabs(4); // 我的推荐随点赞变化，回去重建并恢复位置
        });
        return box;
    }

    // 详情里点赞后，底下各页同一张卡片的爱心/数字原地同步，不用重建底下页面
    void syncCardLikes(long postId, boolean liked, int n) {
        java.util.List<View> roots = new ArrayList<>(tabViews.values());
        roots.addAll(overlays);
        for (View r : roots) syncCardLikesIn(r, postId, liked, n);
    }
    void syncCardLikesIn(View v, long postId, boolean liked, int n) {
        Object tag = v.getTag();
        if (tag instanceof Object[]) {
            Object[] h = (Object[]) tag;
            if (h.length == 5 && h[0] instanceof Long && (Long) h[0] == postId) {
                ((boolean[]) h[3])[0] = liked; ((int[]) h[4])[0] = n;
                ((IconView) h[1]).setState(liked ? RED : SUB, liked);
                ((TextView) h[2]).setText(fmtCount(n));
                ((TextView) h[2]).setTextColor(liked ? RED : SUB);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) syncCardLikesIn(g.getChildAt(i), postId, liked, n);
        }
    }

    // v83 测试澄清：视频要同高，卡片不用同高；带照片或视频的帖子，
    // 照片封面和视频封面要同高。媒体封面统一204（照片/视频第一帧同高，
    // 也与纯文字彩色区204同高、底边对齐），纯文字卡=彩色区204+
    // 头像点赞行32=236，卡片不再强制同高，左右错落跟小红书一样。
    // v85 真机测试截图：标题上下间距要一样、现在太大了。旧版标题区固定
    // 50dp两行高垂直居中，一行标题上下留大片空白且不对称。改标题按
    // 实际行数自适应高（卡片wrap_content）。
    // v88 按参考截图量测：封面底到标题顶约9dp，标题底到头像顶
    // 约8dp，标题/头像左缩进约9dp（原6/6/8偏挤、标题贴封面）。
    // 两列等宽，下一张进当前较矮的一列；封面铺满裁切不变形拉伸。
    // 主页/帖子/分类/个人主页/我的/帖子列表全部走这一套。
    GradientDrawable topRound(int color, int r) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); float rr = dp(r);
        g.setCornerRadii(new float[]{rr, rr, rr, rr, 0, 0, 0, 0}); return g;
    }
    java.util.List<String> postMediaPaths(Post p) {
        java.util.List<String> out = new ArrayList<>();
        if (p.media != null) for (String mp : p.media.split("\n")) if (!mp.trim().isEmpty()) out.add(mp.trim());
        return out;
    }
    int postColumnWidthDp() {
        float density = getResources().getDisplayMetrics().density;
        int screenDp = Math.round(getResources().getDisplayMetrics().widthPixels / density);
        return Math.max(140, Math.min(220, (screenDp - 32 - 8) / 2));
    }
    int[] longImgMediaSize(String path) {
        int[] hit = mediaSizeCache.get(path); if (hit != null) return hit;
        int[] size;
        if (isVideoPath(path)) size = videoSize(path);
        else {
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
            try { BitmapFactory.decodeFile(path, o); } catch (Exception ignored) {}
            size = o.outWidth > 0 && o.outHeight > 0 ? new int[]{o.outWidth, o.outHeight} : new int[]{4, 3};
        }
        if (mediaSizeCache.size() > 120) mediaSizeCache.clear();
        mediaSizeCache.put(path, size); return size;
    }
    static final int POST_COVER_H_DP = 204; // 照片/视频封面同高
    static final int POST_TEXT_COVER_H_DP = 204; // 纯文字彩色区（标题在内）
    static final int POST_TITLE_GAP_DP = 9; // v88 小红书式：封面到标题9dp
    static final int POST_META_H_DP = 32;
    int postCoverHeightDp(Post p) {
        // v83 照片封面与视频封面同高204，与纯文字彩色区也同高
        return postMediaPaths(p).isEmpty() ? POST_TEXT_COVER_H_DP : POST_COVER_H_DP;
    }
    int postTitleLines(Post p) {
        String title = p.title == null ? "" : p.title.trim(); if (title.isEmpty()) return 1;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG); paint.setTextSize(dp(15)); paint.setTypeface(Typeface.DEFAULT_BOLD);
        float avail = dp(Math.max(80, postColumnWidthDp() - 18));
        return Math.max(1, Math.min(2, (int) Math.ceil(paint.measureText(title) / avail)));
    }
    int postTitleHeightDp(Post p) {
        // v88 仅供瀑布分列估高：上间距9 + 每行约20 + 行距2 + 下间距2
        // （标题底到头像顶 = 2 + 头像行上padding6 = 8dp，小红书式）
        int lines = postTitleLines(p);
        return POST_TITLE_GAP_DP + lines * 20 + (lines - 1) * 2 + 2;
    }
    int postCardHeightDp(Post p) {
        // v88 卡片不用同高：一行媒体约204+31+32=267，两行约289，纯文字204+32=236
        return postMediaPaths(p).isEmpty()
            ? POST_TEXT_COVER_H_DP + POST_META_H_DP
            : POST_COVER_H_DP + postTitleHeightDp(p) + POST_META_H_DP;
    }
    View postWaterfall(List<Post> posts) {
        LinearLayout cols = row(); cols.setGravity(Gravity.TOP);
        LinearLayout left = col(), right = col();
        LinearLayout.LayoutParams lp1 = lp(0, -2); lp1.weight = 1; left.setLayoutParams(lp1);
        LinearLayout.LayoutParams lp2 = lp(0, -2); lp2.weight = 1; right.setLayoutParams(lp2);
        int leftH = 0, rightH = 0;
        for (Post p : posts) {
            // v83 卡片不用同高：下一张进当前较矮的一列，左右错落跟小红书一样
            boolean toLeft = leftH <= rightH;
            (toLeft ? left : right).addView(postCard(p, toLeft));
            if (toLeft) leftH += postCardHeightDp(p) + 8; else rightH += postCardHeightDp(p) + 8;
        }
        cols.addView(left); cols.addView(right); return cols;
    }
    LinearLayout postCardMeta(Post p) {
        LinearLayout meta = row(); meta.setPadding(dp(9), dp(6), dp(6), dp(6)); // v88 左缩进9与标题对齐（小红书式）
        meta.setClipChildren(false); meta.setClipToPadding(false);
        meta.setLayoutParams(lp(-1, dp(POST_META_H_DP))); meta.setGravity(Gravity.CENTER_VERTICAL);
        meta.addView(avatar(p.author, 20));
        TextView name = tv(p.author, 12, SUB, false);
        name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END); name.setPadding(dp(6), 0, dp(4), 0);
        LinearLayout.LayoutParams np = lp(0, -2); np.weight = 1; name.setLayoutParams(np); meta.addView(name);
        meta.addView(cardLike(p)); return meta;
    }
    View postCard(Post p, boolean isLeft) {
        LinearLayout card = col(); card.setBackground(softCard(8)); card.setElevation(0); card.setClipToOutline(true);
        card.setContentDescription(p.title);
        LinearLayout.LayoutParams cp = lp(-1, -2); // v85 高度随标题实际行数，不再固定撑高
        cp.setMargins(dp(isLeft ? 0 : 4), 0, dp(isLeft ? 4 : 0), dp(8)); card.setLayoutParams(cp);
        java.util.List<String> media = postMediaPaths(p); int coverH = postCoverHeightDp(p);
        if (!media.isEmpty()) {
            String coverPath = media.get(0);
            FrameLayout coverBox = new FrameLayout(this);
            coverBox.setBackground(topRound(0xFFDCE8DC, 8)); coverBox.setClipToOutline(true);
            coverBox.setOutlineProvider(new ViewOutlineProvider() {
                public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight() + dp(8), dp(8)); }
            });
            if (isVideoPath(coverPath)) {
                FrameLayout cov = videoCover(coverPath, 0);
                if (cov.getChildCount() > 1) cov.getChildAt(1).setLayoutParams(new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));
                coverBox.addView(cov, new FrameLayout.LayoutParams(-1, -1));
            } else {
                coverBox.addView(mediaThumb(coverPath, postColumnWidthDp()), new FrameLayout.LayoutParams(-1, -1));
            }
            // v110 功能需求：帖子右上不要照片数量
            coverBox.setLayoutParams(lp(-1, dp(coverH))); card.addView(coverBox);
            TextView title = tv(p.title, 15, INK, true);
            title.setMaxLines(2); title.setEllipsize(TextUtils.TruncateAt.END); title.setLineSpacing(dp(2), 1f);
            title.setIncludeFontPadding(false); // 去字体额外上下留白，间距只由padding决定、上下可控一致
            // v88 小红书式：上间距9dp；下间距2 + 头像行上padding6 = 8dp；左右缩进9
            title.setPadding(dp(9), dp(POST_TITLE_GAP_DP), dp(9), dp(2));
            title.setLayoutParams(lp(-1, -2)); // 按实际行数高，一行不再撑50dp大空白
            card.addView(title);
            card.addView(postCardMeta(p)); card.setOnClickListener(v -> showDetail(p.id)); return card;
        }
        LinearLayout cover = col(); cover.setBackground(topRound(pastel(p.color), 8));
        cover.setPadding(dp(14), dp(10), dp(14), dp(12));
        TextView quote = tv("\u201C", 24, 0xFFB9B3CC, true); quote.setLineSpacing(0, 0.7f); cover.addView(quote);
        View spacer = new View(this); spacer.setLayoutParams(lp(-1, dp(4))); cover.addView(spacer);
        TextView title = tv(p.title, 16, INK, true);
        title.setMaxLines(3); title.setEllipsize(TextUtils.TruncateAt.END); title.setLineSpacing(dp(3), 1f); cover.addView(title);
        View dash = new View(this); dash.setBackground(round(0xFFB9B3CC, 2));
        LinearLayout.LayoutParams dashP = lp(dp(26), dp(4)); dashP.setMargins(0, dp(9), 0, 0); dash.setLayoutParams(dashP); cover.addView(dash);
        View fill = new View(this); LinearLayout.LayoutParams fillP = lp(-1, 0); fillP.weight = 1; fill.setLayoutParams(fillP); cover.addView(fill);
        cover.setLayoutParams(lp(-1, dp(coverH))); card.addView(cover);
        card.addView(postCardMeta(p)); card.setOnClickListener(v -> showDetail(p.id)); return card;
    }

    View topBar(String title, View right) {
        LinearLayout bar = row(); bar.setBackgroundColor(BG); bar.setPadding(dp(6), dp(6), dp(12), dp(6));
        bar.addView(backBtn());
        TextView t = tv(title, 17, INK, true);
        LinearLayout.LayoutParams p = lp(0, -2); p.weight = 1; t.setLayoutParams(p); bar.addView(t);
        if (right != null) bar.addView(right);
        return bar;
    }

    // 转发给论坛好友：选人弹层，选完把帖子以私信发过去（对方点开看标题正文）
    void showForwardPicker(Post p) {
        if (!loggedIn()) { showLogin(); return; }
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20));
        sheet.setClipToOutline(true);
        sheet.setPadding(dp(16), dp(10), dp(16), dp(26));
        View grab = new View(this);
        grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(10));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        TextView title = tv("转发给好友", 16, INK, true);
        title.setPadding(0, 0, 0, dp(8)); sheet.addView(title);
        LinearLayout list = col();
        java.util.List<String> names = new ArrayList<>();
        for (String gc : db.myGroupCodes(me())) names.add(groupKey(gc)); // v103 也能转发到群聊
        names.addAll(db.mentionCandidates(me()));
        if (names.isEmpty()) {
            TextView e = tv("还没有可以转发的好友", 14, SUB, false);
            e.setGravity(Gravity.CENTER); e.setPadding(0, dp(22), 0, dp(22)); list.addView(e);
        }
        final Runnable[] closer = new Runnable[1];
        int fwdIdx = 0;
        for (String name : names) {
            if (fwdIdx++ > 0) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F2F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(52), 0, 0, 0); div.setLayoutParams(divP); list.addView(div);
            }
            LinearLayout line = row(); line.setPadding(0, dp(9), 0, dp(9));
            line.addView(avatar(name, 40));
            TextView nm = tv(displayName(name), 15, INK, false);
            nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
            nm.setPadding(dp(12), 0, 0, 0);
            LinearLayout.LayoutParams ccp = lp(0, -2); ccp.weight = 1; nm.setLayoutParams(ccp);
            line.addView(nm);
            pressBg(line);
            line.setOnClickListener(v -> showForwardSendSheet(p, name, closer[0]));
            list.addView(line);
        }
        ScrollView sv = new ScrollView(this); sv.addView(list);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        sv.setScrollbarFadingEnabled(false);
        int listH = names.isEmpty() ? dp(80) : names.size() * dp(59);
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.62f);
        sv.setLayoutParams(lp(-1, Math.min(listH, maxH)));
        sheet.addView(sv);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }

    // 转发选中好友后的微信式「发送给」窗口：发送给头像昵称、内容预览+详情、
    // 发消息输入框（无麦克风、不要语音转文字）+表情、取消/发送；点输入框键盘升起
    // 发送按钮移到输入框右边，表情面板最近使用/所有表情
    void showForwardSendSheet(Post p, String name, Runnable pickerCloser) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(0xFFF3F3F3, 16));
        sheet.setClipToOutline(true);
        sheet.setPadding(dp(18), dp(18), dp(18), dp(18));
        sheet.addView(tv("发送给：", 15, 0xFF111111, false));
        LinearLayout who = row(); who.setPadding(0, dp(12), 0, dp(14));
        who.addView(avatar(name, 44));
        TextView nm = tv(displayName(name), 16, 0xFF111111, false);
        nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
        nm.setPadding(dp(12), 0, dp(8), 0);
        LinearLayout.LayoutParams nmP = lp(0, -2); nmP.weight = 1; nm.setLayoutParams(nmP);
        who.addView(nm);
        who.addView(tv("›", 16, 0xFFB2B2B2, false));
        sheet.addView(who);
        // 内容预览卡：帖子标题/正文 + 右边详情（点开看帖子）
        LinearLayout preview = row();
        preview.setBackground(round(0xFFFFFFFF, 10));
        preview.setPadding(dp(14), dp(14), dp(14), dp(14));
        String previewText = p.title + (p.body == null || p.body.isEmpty() ? "" : "  " + p.body);
        TextView pv = tv(previewText, 15, 0xFF555555, false);
        pv.setSingleLine(true); pv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams pvP = lp(0, -2); pvP.weight = 1; pv.setLayoutParams(pvP);
        preview.addView(pv);
        TextView detail = tv("详情", 14, 0xFF576B95, false);
        detail.setPadding(dp(12), dp(2), dp(2), dp(2));
        preview.addView(detail);
        sheet.addView(preview);
        // 发消息输入行：白框 + 表情图标 + 右边发送（键盘/表情打开时出现）
        LinearLayout inputRow = row();
        LinearLayout.LayoutParams irP = lp(-1, -2); irP.setMargins(0, dp(12), 0, 0); inputRow.setLayoutParams(irP);
        EditText msg = new EditText(this);
        msg.setHint("发消息"); msg.setHintTextColor(0xFFB2B2B2);
        msg.setTextSize(16); msg.setTextColor(0xFF111111); msg.setSingleLine(true);
        msg.setBackground(round(0xFFFFFFFF, 8));
        msg.setPadding(dp(12), dp(11), dp(12), dp(11));
        LinearLayout.LayoutParams msgP = lp(0, -2); msgP.weight = 1; msg.setLayoutParams(msgP);
        inputRow.addView(msg);
        FrameLayout emojiBox = new FrameLayout(this);
        IconView emojiIcon = new IconView(this, "emoji", 0xFF111111);
        emojiBox.addView(emojiIcon, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        LinearLayout.LayoutParams ebP = lp(dp(44), dp(44)); ebP.setMargins(dp(4), 0, 0, 0);
        emojiBox.setLayoutParams(ebP);
        emojiBox.setContentDescription("表情");
        inputRow.addView(emojiBox);
        TextView inlineSend = tv("发送", 15, 0xFFFFFFFF, false);
        inlineSend.setGravity(Gravity.CENTER);
        inlineSend.setBackground(round(0xFF07C160, 6));
        inlineSend.setPadding(dp(16), dp(9), dp(16), dp(9));
        LinearLayout.LayoutParams isP = lp(-2, -2); isP.setMargins(dp(4), 0, 0, 0);
        inlineSend.setLayoutParams(isP);
        inlineSend.setVisibility(View.GONE);
        inputRow.addView(inlineSend);
        sheet.addView(inputRow);
        // 表情面板（最近使用 / 所有表情），默认收起
        View emojiPanel = makeEmojiPanel(msg, null, "最近使用", "所有表情");
        emojiPanel.setBackgroundColor(0xFFF3F3F3);
        LinearLayout.LayoutParams epP = lp(-1, -2); epP.setMargins(-dp(18), dp(10), -dp(18), -dp(18));
        emojiPanel.setLayoutParams(epP);
        sheet.addView(emojiPanel);
        // 底部取消 / 发送（键盘或表情打开时收起，发送移到输入框右边）
        LinearLayout btnRow = row(); btnRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams brP = lp(-1, -2); brP.setMargins(0, dp(18), 0, dp(2)); btnRow.setLayoutParams(brP);
        TextView cancel = tv("取消", 16, 0xFF111111, false);
        cancel.setGravity(Gravity.CENTER); cancel.setBackground(round(0xFFE9E9E9, 8));
        cancel.setPadding(dp(44), dp(12), dp(44), dp(12));
        btnRow.addView(cancel);
        TextView send = tv("发送", 16, 0xFFFFFFFF, false);
        send.setGravity(Gravity.CENTER); send.setBackground(round(0xFF07C160, 8));
        send.setPadding(dp(44), dp(12), dp(44), dp(12));
        LinearLayout.LayoutParams sendP = lp(-2, -2); sendP.setMargins(dp(14), 0, 0, 0); send.setLayoutParams(sendP);
        btnRow.addView(send);
        sheet.addView(btnRow);

        final Runnable prevKeyboardListener = keyboardListener;
        final Runnable[] closer = new Runnable[1];
        final boolean[] closed = {false};
        Runnable updateMode = () -> {
            boolean expanded = keyboardUp || emojiPanel.getVisibility() == View.VISIBLE;
            btnRow.setVisibility(expanded ? View.GONE : View.VISIBLE);
            inlineSend.setVisibility(expanded ? View.VISIBLE : View.GONE);
            emojiIcon.setType(emojiPanel.getVisibility() == View.VISIBLE ? "keyboard" : "emoji");
        };
        Runnable closeSheet = () -> {
            if (closed[0]) return; closed[0] = true;
            keyboardListener = prevKeyboardListener;
            if (activeEmojiPanel == emojiPanel) activeEmojiPanel = null;
            msg.clearFocus(); hideKeyboard(msg);
            if (closer[0] != null) closer[0].run();
            // 关掉发送窗后返回键回到选人弹层
            if (pickerCloser != null) activeSheetClose = pickerCloser;
        };
        Runnable doSend = () -> {
            // 转发存帖子 id（media 列），气泡带封面、点开进详情
            db.addMessage(me(), name, p.title, true, "forward", "" + p.id, 0);
            String extra = msg.getText().toString().trim();
            if (!extra.isEmpty()) db.addMessage(me(), name, extra, true);
            prefs.edit().remove(acctKey("deleted_chat_", name)).remove(acctKey("hidden_chat_", name)).apply();
            invalidateTabs(3);
            toast("已转发给 " + displayName(name));
            closeSheet.run();
            if (pickerCloser != null) pickerCloser.run();
        };
        cancel.setOnClickListener(v -> closeSheet.run());
        send.setOnClickListener(v -> doSend.run());
        inlineSend.setOnClickListener(v -> doSend.run());
        detail.setOnClickListener(v -> {
            closeSheet.run();
            if (pickerCloser != null) pickerCloser.run();
            new android.os.Handler().postDelayed(() -> showDetail(p.id), 300);
        });
        msg.setOnClickListener(v -> {
            if (emojiPanel.getVisibility() == View.VISIBLE) swapPanelToKeyboard(emojiPanel, msg);
            else focusSay(msg);
            updateMode.run();
            new android.os.Handler().postDelayed(updateMode, 380);
        });
        emojiBox.setOnClickListener(v -> {
            toggleEmojiPanel(emojiPanel, msg);
            updateMode.run();
            // 键盘/面板等高换位结束后稍后再对一次按钮位置
            new android.os.Handler().postDelayed(updateMode, 380);
        });
        keyboardListener = updateMode;
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closeSheet;
        dim.setOnClickListener(v -> closeSheet.run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
        updateMode.run();
    }

    // 评论长按菜单（小红书式底部菜单，图标+文字）：回复/收藏/复制/引用发笔记/私信/置顶/删除/不喜欢/举报
    // v106 真机测试截图：自己评论长按菜单里没有删除。自己发的评论、自己帖子下的评论、
    // 管理员都可删（小红书式帖主可删自己帖子下的评论）；删主评论连同它的回复一起删。
    // v108 真机测试截图：菜单再加「置顶」。自己评论/自己帖子下/管理员可置顶任意一条评论
    // （含楼中回复），每帖只置顶一条，置顶的排评论区最前并带「置顶」标，再长按可取消。
    void showCommentMenu(Comment c, Post p, Runnable onReply, Runnable onChanged) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x00000000); // 长按画面不变暗（v70）
        LinearLayout sheet = col();
        sheet.setPadding(dp(10), 0, dp(10), dp(12));
        View grab = new View(this);
        grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, dp(8), 0, dp(10));
        grab.setLayoutParams(grabP);
        LinearLayout grabWrap = col(); grabWrap.setBackground(sheetBg(0xFFF6F6F6, 18));
        grabWrap.addView(grab);
        sheet.addView(grabWrap);
        final Runnable[] closer = new Runnable[1];
        java.util.List<String[]> items = new ArrayList<>();
        items.add(new String[]{"chatbubble", "回复"});
        items.add(new String[]{"star", "收藏"});
        items.add(new String[]{"copy", "复制"});
        items.add(new String[]{"quote", "引用发笔记"});
        if (!c.author.equals(me())) items.add(new String[]{"sendplane", "私信"});
        boolean canPin = loggedIn() && (c.author.equals(me()) || p.author.equals(me()) || isAdmin());
        if (canPin) items.add(new String[]{"thumbtack", c.pinned ? "取消置顶" : "置顶"});
        boolean canDelete = loggedIn() && (c.author.equals(me()) || p.author.equals(me()) || isAdmin());
        if (canDelete) items.add(new String[]{"trash", "删除"});
        LinearLayout card = col(); card.setBackground(softCard(20)); softElev(card, 8);
        for (int i = 0; i < items.size(); i++) {
            final String label = items.get(i)[1];
            if (i > 0) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F2F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2)); divP.setMargins(dp(58), 0, dp(16), 0);
                div.setLayoutParams(divP); card.addView(div);
            }
            LinearLayout line = row(); line.setPadding(dp(18), dp(15), dp(16), dp(15));
            int itemColor = label.equals("删除") ? RED : INK;
            IconView iv = new IconView(this, items.get(i)[0], itemColor);
            iv.setLayoutParams(lp(dp(24), dp(24))); line.addView(iv);
            TextView t = tv(label, 16, itemColor, false); t.setPadding(dp(16), 0, 0, 0); line.addView(t);
            line.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) v.setBackgroundColor(0xFFF2F2F2);
                else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) v.setBackgroundColor(0x00000000);
                return false;
            });
            line.setOnClickListener(v -> {
                if (closer[0] != null) closer[0].run();
                new android.os.Handler().postDelayed(() -> {
                    if (label.equals("回复")) { if (onReply != null) onReply.run(); }
                    else if (label.equals("收藏")) {
                        if (!p.faved) { db.toggleFav(p.id, me()); p.faved = true; p.favs++; invalidateTabs(4); }
                        toast("已收藏");
                    } else if (label.equals("复制")) {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("评论", c.body == null ? "" : c.body));
                        toast("已复制");
                    } else if (label.equals("引用发笔记")) {
                        showForwardPicker(p);
                    } else if (label.equals("私信")) {
                        if (loggedIn()) showChat(c.author); else showLogin();
                    } else if (label.equals("置顶") || label.equals("取消置顶")) {
                        boolean pin = label.equals("置顶");
                        db.setCommentPinned(p.id, c.id, pin);
                        toast(pin ? "已置顶评论" : "已取消置顶");
                        if (onChanged != null) onChanged.run();
                    } else if (label.equals("删除")) {
                        int replyN = c.parent == 0 ? db.commentReplyCount(c.id) : 0;
                        String msg = replyN > 0
                            ? "删掉这条评论吗？它下面的 " + replyN + " 条回复会一起删掉，删掉后不能恢复。"
                            : "删掉这条评论吗？删掉后不能恢复。";
                        showWeChatSheet(null, msg,
                            new String[]{"删除评论"}, new boolean[]{true},
                            new Runnable[]{() -> {
                                db.deleteComment(c.id);
                                toast("已删除");
                                invalidateTabs(3);
                                if (onChanged != null) onChanged.run();
                            }});
                    }
                }, 240);
            });
            card.addView(line);
        }
        sheet.addView(card);
        if (!c.author.equals(me())) {
            LinearLayout card2 = col(); card2.setBackground(softCard(20)); softElev(card2, 8);
            LinearLayout.LayoutParams card2P = lp(-1, -2); card2P.setMargins(0, dp(8), 0, 0); card2.setLayoutParams(card2P);
            String[][] danger = {{"sadface", "不喜欢"}, {"warn", "举报"}};
            for (int i = 0; i < danger.length; i++) {
                final String label = danger[i][1];
                if (i > 0) {
                    View div = new View(this); div.setBackgroundColor(0xFFF0F2F0);
                    LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2)); divP.setMargins(dp(58), 0, dp(16), 0);
                    div.setLayoutParams(divP); card2.addView(div);
                }
                LinearLayout line = row(); line.setPadding(dp(18), dp(15), dp(16), dp(15));
                IconView iv = new IconView(this, danger[i][0], INK);
                iv.setLayoutParams(lp(dp(24), dp(24))); line.addView(iv);
                TextView t = tv(label, 16, INK, false); t.setPadding(dp(16), 0, 0, 0);
                LinearLayout.LayoutParams tp = lp(0, -2); tp.weight = 1; t.setLayoutParams(tp); line.addView(t);
                if (label.equals("举报")) {
                    IconView chev = new IconView(this, "chevron", SUB);
                    chev.setLayoutParams(lp(dp(18), dp(18))); line.addView(chev);
                }
                line.setOnTouchListener((v, e) -> {
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) v.setBackgroundColor(0xFFF2F2F2);
                    else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) v.setBackgroundColor(0x00000000);
                    return false;
                });
                line.setOnClickListener(v -> {
                    if (closer[0] != null) closer[0].run();
                    new android.os.Handler().postDelayed(() -> {
                        if (label.equals("不喜欢")) toast("已减少这类评论推荐");
                        else {
                            showReportSheet(c.author, reason -> { db.reportUser(c.author, reason, me()); toast("已举报，管理员会处理"); });
                        }
                    }, 240);
                });
                card2.addView(line);
            }
            sheet.addView(card2);
        }
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }

    // v109 详情媒体轮播（小红书截图）：贴边全宽、无圆角无边距，第一张比例定高
    // （高宽比夹在 3:4 竖图到 4:3 横图之间，超出铺满裁切不变形），左右滑一页一页翻，
    // 下面居中小圆点、当前页红点；只有一张不显示圆点。视频第一帧封面点开原地播放。
    View detailMediaCarousel(java.util.List<String> paths) {
        final int screenW = getResources().getDisplayMetrics().widthPixels;
        int[] first = longImgMediaSize(paths.get(0));
        float ratio = first[0] > 0 ? (float) first[1] / first[0] : 1f;
        ratio = Math.max(0.75f, Math.min(4f / 3f, ratio));
        final int pageH = Math.round(screenW * ratio);
        LinearLayout wrap = col(); wrap.setBackgroundColor(CARD);
        final int pageCount = paths.size();
        final View[] dotViews = new View[pageCount];
        final int[] lastDot = {-1};
        // v110 照片左右滑动跟手+惯性（真机测试截图：滑到一半卡住、太难滑）。
        // 根源：旧版 HorizontalScrollView 自带 touch slop 死区（手指先走一截照片不动），
        // fling 被写死禁用（甩手没有惯性），且必须拖过四分之一屏才翻页，轻甩就弹回。
        // 改自绘翻页：横向超过 5dp 就锁定跟手 1:1 移动（纵向占优不抢、照常上下滚），
        // 松手按速度惯性投影决定翻哪页（轻甩也翻、慢拖过约 1/6 屏也翻，一次最多一页），
        // 减速动画落到整页；首尾橡皮筋阻尼。视频封面点按播放不受影响，拖动会取消点按。
        FrameLayout pager = new FrameLayout(this) {
            float offset = 0, rawOffset = 0, downX = 0, downY = 0, lastX = 0, startOffset = 0;
            int startPage = 0; boolean dragging = false, verticalLock = false;
            VelocityTracker vt = null; android.animation.ValueAnimator anim = null;
            float maxOffset() { return (pageCount - 1) * (float) screenW; }
            float resist(float raw) {
                if (raw < 0) return raw * 0.35f;
                if (raw > maxOffset()) return maxOffset() + (raw - maxOffset()) * 0.35f;
                return raw;
            }
            void layoutPages() {
                for (int i = 0; i < getChildCount(); i++)
                    getChildAt(i).setTranslationX(i * (float) screenW - offset);
                int cur = Math.max(0, Math.min(pageCount - 1, Math.round(offset / (float) screenW)));
                if (cur != lastDot[0]) {
                    lastDot[0] = cur;
                    for (int i = 0; i < pageCount; i++) {
                        if (dotViews[i] == null) continue;
                        GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL);
                        g.setColor(i == cur ? RED : 0xFFD8D8D8); dotViews[i].setBackground(g);
                    }
                }
            }
            void begin(MotionEvent e) {
                if (anim != null) { anim.cancel(); anim = null; }
                downX = lastX = e.getX(); downY = e.getY();
                startOffset = rawOffset = offset;
                startPage = Math.max(0, Math.min(pageCount - 1, Math.round(offset / (float) screenW)));
                dragging = false; verticalLock = false;
                if (vt != null) vt.recycle();
                vt = VelocityTracker.obtain(); vt.addMovement(e);
            }
            boolean tryStartDrag(MotionEvent e) {
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (!verticalLock && Math.abs(dy) > dp(10) && Math.abs(dy) > Math.abs(dx)) verticalLock = true;
                if (!dragging && !verticalLock && Math.abs(dx) > dp(5) && Math.abs(dx) > Math.abs(dy) * 1.05f) {
                    dragging = true; lastX = e.getX();
                    rawOffset = startOffset - dx; offset = resist(rawOffset); layoutPages();
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                return false;
            }
            void settle(boolean cancelled) {
                float vx = 0;
                if (vt != null) { vt.computeCurrentVelocity(1000); vx = vt.getXVelocity(); vt.recycle(); vt = null; }
                int target;
                if (cancelled) {
                    target = Math.round(offset / (float) screenW);
                } else {
                    // 惯性投影：按松手速度再滑约 160ms 落到哪页
                    target = Math.round((offset - vx * 0.16f) / (float) screenW);
                    if (vx < -dp(300)) target = Math.max(target, startPage + 1); // 向左轻甩就翻下一页
                    if (vx > dp(300)) target = Math.min(target, startPage - 1);
                    if (Math.abs(offset - startPage * (float) screenW) < dp(24) && Math.abs(vx) < dp(300))
                        target = startPage; // 只蹭了一点点就回原页
                }
                target = Math.max(startPage - 1, Math.min(startPage + 1, target));
                target = Math.max(0, Math.min(pageCount - 1, target));
                final float from = offset, to = target * (float) screenW;
                if (Math.abs(to - from) < 1f) { offset = rawOffset = to; layoutPages(); return; }
                long dur = Math.round(Math.abs(to - from) / Math.max(Math.abs(vx), dp(900)) * 1000f);
                dur = Math.max(180, Math.min(380, dur));
                anim = android.animation.ValueAnimator.ofFloat(from, to);
                anim.setDuration(dur);
                anim.setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
                anim.addUpdateListener(a -> { offset = rawOffset = (Float) a.getAnimatedValue(); layoutPages(); });
                anim.start();
            }
            public boolean onInterceptTouchEvent(MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: begin(e); return false;
                    case MotionEvent.ACTION_MOVE:
                        if (vt != null) vt.addMovement(e);
                        return tryStartDrag(e);
                    case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                        if (!dragging && vt != null) { vt.recycle(); vt = null; }
                        return false;
                }
                return false;
            }
            public boolean onTouchEvent(MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (vt == null) begin(e); else if (vt != null) vt.addMovement(e);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (vt != null) vt.addMovement(e);
                        if (!dragging) tryStartDrag(e);
                        else {
                            rawOffset -= e.getX() - lastX; lastX = e.getX();
                            offset = resist(rawOffset); layoutPages();
                        }
                        return true;
                    case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                        if (dragging) settle(e.getActionMasked() == MotionEvent.ACTION_CANCEL);
                        else if (vt != null) { vt.recycle(); vt = null; }
                        dragging = false;
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                        return true;
                }
                return true;
            }
        };
        pager.setClipChildren(true); pager.setClipToPadding(true);
        pager.setBackgroundColor(CARD);
        for (String rawPath : paths) {
            final String path = rawPath;
            if (isVideoPath(path)) {
                FrameLayout cov = videoCover(path, 0);
                cov.setOnClickListener(v -> playVideoInline(cov, path));
                pager.addView(cov, new FrameLayout.LayoutParams(screenW, pageH));
            } else {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackgroundColor(0xFFF0F3F0);
                Bitmap bm = cachedBitmap(path, screenW);
                if (bm != null) iv.setImageBitmap(bm);
                pager.addView(iv, new FrameLayout.LayoutParams(screenW, pageH));
            }
        }
        // 初始页位置（子 view 加完后统一摆位，圆点在下面建好后由 lastDot 逻辑点亮）
        for (int i = 0; i < pager.getChildCount(); i++)
            pager.getChildAt(i).setTranslationX(i * (float) screenW);
        pager.setLayoutParams(lp(-1, pageH));
        wrap.addView(pager);
        if (pageCount > 1) {
            LinearLayout dots = row(); dots.setGravity(Gravity.CENTER);
            dots.setPadding(0, dp(10), 0, dp(2));
            for (int i = 0; i < pageCount; i++) {
                View d = new View(this);
                GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL);
                g.setColor(i == 0 ? RED : 0xFFD8D8D8); d.setBackground(g);
                LinearLayout.LayoutParams dpP = lp(dp(6), dp(6));
                if (i > 0) dpP.setMargins(dp(5), 0, 0, 0);
                d.setLayoutParams(dpP); dotViews[i] = d; dots.addView(d);
            }
            lastDot[0] = 0;
            wrap.addView(dots);
        }
        return wrap;
    }

    void showDetail(long id) {
        Post p = db.post(id); if (p == null) return;
        // v116 打开帖子时自动把旧模拟评论重写去重贴合（每帖只修一次，纯本地不联网）
        if (prefs != null && !prefs.getBoolean("dev_repair_v116_post_" + id, false)
                && db.devPostHasBotComments(id)) {
            try { devRepairPost(p); } catch (Exception ignored) {}
            prefs.edit().putBoolean("dev_repair_v116_post_" + id, true).apply();
        }
        // v109 有照片/视频的帖子按参考截图：白底、媒体贴边全宽在最上面，
        // 下面小圆点，再下面标题/正文/标签；纯文字帖保持原样。
        java.util.List<String> detailMedia = postMediaPaths(p);
        boolean hasMedia = !detailMedia.isEmpty();
        int detailBg = hasMedia ? CARD : BG;
        // 详情页 FrameLayout：正文滚动区全高，底栏/展开区悬浮锚定底部。
        // 旧版三者纵向排队，展开区出现先把正文顶上去一截、键盘升起再顶一截（两步跳），
        // 收起时展开区掉到底部再换底栏；悬浮锚定后展开/收起只换底部那一块，正文不动。
        FrameLayout page = new FrameLayout(this); page.setBackgroundColor(detailBg);
        LinearLayout pageCol = col(); pageCol.setBackgroundColor(detailBg);
        page.addView(pageCol, new FrameLayout.LayoutParams(-1, -1));
        // 顶栏（网页版小红书式）：左返回 + 头像 + 姓名，右关注描边胶囊 + 分享箭头
        LinearLayout bar = row(); bar.setBackgroundColor(detailBg); bar.setPadding(dp(6), dp(6), dp(10), dp(6));
        bar.addView(backBtn());
        View authorAvatar = avatar(p.author, 32);
        authorAvatar.setOnClickListener(v -> showProfile(p.author));
        bar.addView(authorAvatar);
        TextView an = tv(displayName(p.author), 15, INK, true);
        an.setTag("authorNameView:" + p.author);
        an.setOnClickListener(v -> showProfile(p.author));
        an.setSingleLine(true); an.setEllipsize(TextUtils.TruncateAt.END); an.setPadding(dp(8), 0, dp(6), 0);
        LinearLayout.LayoutParams ap = lp(0, -2); ap.weight = 1; an.setLayoutParams(ap); bar.addView(an);
        if (!p.author.equals(me())) {
            final boolean[] fol = {db.isFollowing(me(), p.author)};
            boolean followsMe = db.isFollowing(p.author, me());
            // v109 照片帖顶栏关注红描边（小红书截图），已关注变灰；纯文字帖保持绿色
            java.util.function.IntSupplier followColor = () -> hasMedia ? (fol[0] ? 0xFF999999 : RED) : GREEN;
            TextView fb = tv(fol[0] ? (followsMe ? "\u4e92\u5173" : "\u5df2\u5173\u6ce8") : (followsMe ? "\u56de\u5173" : "\u5173\u6ce8"), 13, followColor.getAsInt(), true);
            fb.setGravity(Gravity.CENTER); fb.setPadding(dp(16), dp(6), dp(16), dp(6));
            fb.setBackground(roundStroke(CARD, followColor.getAsInt(), 20));
            fb.setOnClickListener(v -> {
                if (!loggedIn()) { showLogin(); return; }
                db.toggleFollow(me(), p.author); fol[0] = !fol[0]; invalidateTabs(1, 4);
                fb.setText(fol[0] ? (followsMe ? "\u4e92\u5173" : "\u5df2\u5173\u6ce8") : (followsMe ? "\u56de\u5173" : "\u5173\u6ce8"));
                fb.setTextColor(followColor.getAsInt());
                fb.setBackground(roundStroke(CARD, followColor.getAsInt(), 20));
            });
            bar.addView(fb);
        }
        IconView share = new IconView(this, "share", INK);
        LinearLayout.LayoutParams shp = lp(dp(28), dp(28)); shp.setMargins(dp(12), 0, dp(2), 0); share.setLayoutParams(shp);
        share.setOnClickListener(v -> showForwardPicker(p));
        bar.addView(share);
        pageCol.addView(bar);
        // 正文：纯文本帖不显示彩色卡片封面，直接标题+正文。
        // v109 有媒体时媒体轮播贴边在最上面，标题/正文/标签在圆点下面（小红书截图）。
        LinearLayout body = col(); body.setBackgroundColor(detailBg);
        LinearLayout content;
        if (hasMedia) {
            body.addView(detailMediaCarousel(detailMedia));
            content = col(); content.setBackgroundColor(CARD);
            content.setPadding(dp(16), dp(12), dp(16), dp(16));
            body.addView(content);
        } else {
            body.setPadding(dp(16), dp(12), dp(16), dp(16));
            content = body;
        }
        TextView title = tv(p.title, hasMedia ? 18 : 19, INK, true); title.setLineSpacing(dp(3), 1f); title.setPadding(0, 0, 0, dp(8)); content.addView(title);
        if (p.body != null && !p.body.trim().isEmpty() && !p.body.trim().equals(p.title == null ? "" : p.title.trim())) {
            TextView bodyTv = tv(p.body, hasMedia ? 16 : 15, INK, false); bodyTv.setLineSpacing(dp(4), 1f); content.addView(bodyTv);
        }
        // 二手金额：详情显示价格（卡片不显示）
        if ("二手交易".equals(p.kind) && p.price != null && !formatPrice(p.price).isEmpty()) {
            TextView priceTv = tv("¥" + formatPrice(p.price), 20, GREEN, true);
            priceTv.setPadding(0, dp(10), 0, 0); content.addView(priceTv);
        }
        // 地点可选：发帖人自己选了添加地点才在详情显示，没选不显示（卡片/动态流不显示）
        if (p.location != null && !p.location.trim().isEmpty()) {
            LinearLayout locRow = row(); locRow.setPadding(0, dp(10), 0, 0);
            IconView pin = new IconView(this, "pin", SUB); pin.setLayoutParams(lp(dp(16), dp(16))); locRow.addView(pin);
            TextView loc = tv(p.location.trim(), 13, SUB, false); loc.setPadding(dp(4), 0, 0, 0); locRow.addView(loc);
            content.addView(locRow);
        }
        if (p.tags != null && !tagsForShow(p.tags).isEmpty()) {
            // v109 照片帖标签在标题正文下面、小红书深蓝（截图）；纯文字帖保持绿色小字
            TextView tg = tv(tagsForShow(p.tags), hasMedia ? 16 : 13, hasMedia ? 0xFF1D4E89 : GREEN, false);
            tg.setLineSpacing(dp(4), 1f); tg.setPadding(0, dp(10), 0, 0); content.addView(tg);
        }
        // 编辑于（小红书式）：正文下方、评论区上方灰字，没编辑不显示；只显示时间不带地点
        if (p.editedTs > 0) {
            String editedText = "编辑于 " + timeText(p.editedTs);
            TextView edited = tv(editedText, 13, SUB, false);
            edited.setPadding(0, dp(12), 0, 0);
            content.addView(edited);
            View divider = new View(this);
            divider.setBackgroundColor(0xFFE3EAE3);
            LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1))); divP.setMargins(0, dp(14), 0, 0);
            divider.setLayoutParams(divP);
            content.addView(divider);
        }
        if (p.author.equals(me())) {
            // 作者操作行（网页版）：编辑 / 删除 / 置顶 / 数据分析 同一行
            LinearLayout ops = row(); ops.setPadding(0, dp(14), 0, 0);
            TextView editPost = chip("编辑", false);
            editPost.setOnClickListener(v -> showPublish(id));
            ops.addView(editPost);
            TextView del = chip("\u5220\u9664", false);
            LinearLayout.LayoutParams delOpP = lp(-2, -2); delOpP.setMargins(dp(8), 0, 0, 0); del.setLayoutParams(delOpP);
            del.setOnClickListener(v -> showWeChatSheet(null, "删掉这篇帖子吗？删掉后不能恢复。",
                new String[]{"\u5220\u9664帖子"}, new boolean[]{true},
                new Runnable[]{() -> { db.deletePost(id); toast("\u5df2\u5220\u9664"); invalidateTabs(0, 1, 4); popOverlay(); }}));
            ops.addView(del);
            final boolean[] pinned = {p.pinned};
            TextView pinBtn = chip(pinned[0] ? "取消置顶" : "置顶", pinned[0]);
            LinearLayout.LayoutParams pinP = lp(-2, -2); pinP.setMargins(dp(8), 0, 0, 0); pinBtn.setLayoutParams(pinP);
            pinBtn.setOnClickListener(v -> {
                pinned[0] = !pinned[0]; p.pinned = pinned[0];
                db.setPinned(id, pinned[0]); invalidateTabs(0, 1, 4);
                pinBtn.setText(pinned[0] ? "取消置顶" : "置顶");
                pinBtn.setBackground(round(pinned[0] ? GREEN : LIGHT, 18));
                pinBtn.setTextColor(pinned[0] ? 0xFFFFFFFF : INK);
                bounce(pinBtn);
                toast(pinned[0] ? "已置顶" : "已取消置顶");
            });
            ops.addView(pinBtn);
            TextView analytics = chip("数据分析", false);
            LinearLayout.LayoutParams anP = lp(-2, -2); anP.setMargins(dp(8), 0, 0, 0); analytics.setLayoutParams(anP);
            analytics.setOnClickListener(v -> showAnalyticsSheet(p));
            ops.addView(analytics);
            content.addView(ops);
        }
        if (devMode()) {
            // v114 开发者模式下任意帖子详情都能直接改数
            LinearLayout devOps = row(); devOps.setPadding(0, dp(12), 0, 0);
            TextView devBtn = chip("开发者改数", true);
            devBtn.setOnClickListener(v -> showDevEditSheet(id, () -> {
                pendingScrolls = captureScrolls(overlays.peek()); popOverlay(); detailNoSlide = true; showDetail(id);
            }));
            devOps.addView(devBtn);
            TextView devInfo = tv("❤ " + fmtCount(p.likes) + "  ☆ " + fmtCount(p.favs) + "  💬 " + fmtCount(db.commentCount(id)), 13, SUB, false);
            devInfo.setPadding(dp(10), 0, 0, 0); devOps.addView(devInfo);
            content.addView(devOps);
        }
        // 评论区（网页版小红书式）：共N条+排序、头像+有爱评论入口+图片/@/表情、列表点赞踩、展开回复
        final int[] sortMode = {0}; // 0默认 1最新 2最多点赞
        final long[] replyTo = {0}; final String[] replyName = {""};
        final EditText[] sayRef = new EditText[1];
        final View[] emojiPanelRef = new View[1];
        LinearLayout commentBox = col(); content.addView(commentBox);
        final Runnable[] renderComments = new Runnable[1];
        renderComments[0] = () -> {
            commentBox.removeAllViews();
            List<Comment> all = db.comments(id, me(), p.author, sortMode[0]);
            List<Comment> tops = new ArrayList<>();
            Map<Long, List<Comment>> replies = new HashMap<>();
            for (Comment c : all) {
                if (c.parent == 0) tops.add(c);
                else { if (!replies.containsKey(c.parent)) replies.put(c.parent, new ArrayList<>()); replies.get(c.parent).add(c); }
            }
            // v108 置顶评论恒排最前（不随默认/最新/最多点赞排序变）：主评论被置顶的整楼第一；
            // 楼中回复被置顶的，它所在整楼第一、且该回复排到楼内第一条露出（不被折叠藏住）。
            // v112 作者回复别人评论时，在该楼回复里优先排顶部并直接露出；手动置顶仍最优先。
            // Collections.sort 为稳定排序，作者回复之间、其他回复之间都保留当前排序模式的原顺序。
            java.util.Set<Long> pinnedThreads = new java.util.HashSet<>();
            for (Comment c : all) if (c.pinned) pinnedThreads.add(c.parent == 0 ? c.id : c.parent);
            java.util.Collections.sort(tops, (a, b) ->
                Boolean.compare(pinnedThreads.contains(b.id), pinnedThreads.contains(a.id)));
            for (List<Comment> rs : replies.values())
                java.util.Collections.sort(rs, (a, b) -> {
                    int byPinned = Boolean.compare(b.pinned, a.pinned);
                    if (byPinned != 0) return byPinned;
                    return Boolean.compare(p.author.equals(b.author), p.author.equals(a.author));
                });
            LinearLayout head = row(); head.setPadding(0, dp(16), 0, dp(6));
            TextView ch = tv("共 " + all.size() + " 条评论", 15, INK, true);
            head.addView(ch);
            IconView sortIcon = new IconView(this, "sort", INK);
            LinearLayout.LayoutParams sortP = lp(dp(22), dp(22)); sortP.setMargins(dp(6), 0, 0, 0); sortIcon.setLayoutParams(sortP);
            sortIcon.setOnClickListener(v -> {
                String[] opts = {"默认", "最新", "最多点赞"};
                LinearLayout menu = col(); menu.setBackground(softCard(14)); menu.setPadding(dp(6), dp(6), dp(6), dp(6));
                android.widget.PopupWindow pw = new android.widget.PopupWindow(menu, dp(170), -2, true);
                pw.setElevation(dp(3));
                for (int i = 0; i < opts.length; i++) {
                    final int mode = i;
                    LinearLayout item = row(); item.setPadding(dp(12), dp(10), dp(12), dp(10));
                    TextView label = tv(opts[i], 15, INK, sortMode[0] == i);
                    LinearLayout.LayoutParams lbp = lp(0, -2); lbp.weight = 1; label.setLayoutParams(lbp); item.addView(label);
                    if (sortMode[0] == i) item.addView(tv("\u2713", 15, RED, true));
                    item.setOnClickListener(x -> { sortMode[0] = mode; pw.dismiss(); renderComments[0].run(); });
                    menu.addView(item);
                }
                pw.showAsDropDown(sortIcon, -dp(8), dp(4));
            });
            head.addView(sortIcon); commentBox.addView(head);
            // 顶部评论入口（小红书式）：自己头像 + 灰色胶囊输入框，框内右侧麦克风+图片图标
            LinearLayout entry = row(); entry.setPadding(0, 0, 0, dp(2));
            entry.addView(avatar(loggedIn() ? me() : "游", 40));
            LinearLayout pillBox = row();
            pillBox.setBackground(roundStroke(CARD, 0xFFBFD3C2, 22)); pillBox.setElevation(0); // 评论输入框去阴影，左右无切割感
            pillBox.setPadding(dp(14), dp(9), dp(8), dp(9));
            TextView pill = tv("有爱评论，说点儿好听的", 14, 0xFF5F7264, false);
            LinearLayout.LayoutParams pillTextP = lp(0, -2); pillTextP.weight = 1; pill.setLayoutParams(pillTextP);
            pillBox.addView(pill);
            IconView entryMic = new IconView(this, "mic", 0xFF2B2B2B);
            LinearLayout.LayoutParams emP = lp(dp(23), dp(23)); emP.setMargins(dp(6), 0, dp(2), 0); entryMic.setLayoutParams(emP);
            entryMic.setOnClickListener(v -> {
                if (activeComposerVoice != null && activeComposerPage == page) activeComposerVoice.run();
                else openComposerOf(sayRef[0]);
            });
            pillBox.addView(entryMic);
            IconView entryImg = new IconView(this, "image", 0xFF2B2B2B);
            LinearLayout.LayoutParams eiP = lp(dp(23), dp(23)); eiP.setMargins(dp(6), 0, dp(2), 0); entryImg.setLayoutParams(eiP);
            entryImg.setOnClickListener(v -> {
                if (activeComposerOpen != null && activeComposerPage == page) activeComposerOpen.run();
                else openComposerOf(sayRef[0]);
                pickCommentMedia();
            });
            pillBox.addView(entryImg);
            LinearLayout.LayoutParams pillP = lp(0, -2); pillP.weight = 1; pillP.setMargins(dp(10), 0, 0, 0); pillBox.setLayoutParams(pillP);
            View.OnClickListener openText = v -> {
                if (activeComposerOpen != null && activeComposerPage == page) activeComposerOpen.run();
                else openComposerOf(sayRef[0]);
            };
            pillBox.setClickable(true);
            pillBox.setOnClickListener(openText);
            pill.setOnClickListener(openText);
            activeComposerEntry = pillBox;
            entry.addView(pillBox);
            commentBox.addView(entry);
            if (tops.isEmpty()) {
                TextView empty = tv("还没有评论，来抢沙发", 14, SUB, false);
                empty.setGravity(Gravity.CENTER); empty.setPadding(0, dp(26), 0, dp(26));
                commentBox.addView(empty);
            }
            for (Comment c : tops) {
                commentBox.addView(commentRow(c, false, "", p, sayRef, replyTo, replyName, renderComments[0]));
                List<Comment> rs = replies.get(c.id);
                if (rs != null && !rs.isEmpty()) {
                    // 小红书式：先露出第一条回复，其余收在「— 展开 N 条回复」后面
                    commentBox.addView(commentRow(rs.get(0), true, c.author, p, sayRef, replyTo, replyName, renderComments[0]));
                    if (rs.size() > 1) {
                        LinearLayout replyBox = col(); replyBox.setVisibility(View.GONE);
                        for (int i = 1; i < rs.size(); i++) replyBox.addView(commentRow(rs.get(i), true, c.author, p, sayRef, replyTo, replyName, renderComments[0]));
                        LinearLayout expandRow = row();
                        expandRow.setPadding(dp(50), dp(2), 0, dp(6));
                        View dash = new View(this);
                        dash.setBackgroundColor(0xFFB9C4B9);
                        LinearLayout.LayoutParams dashP = lp(dp(24), Math.max(2, dp(1)));
                        dashP.setMargins(0, 0, dp(10), 0); dash.setLayoutParams(dashP);
                        expandRow.addView(dash);
                        TextView expand = tv("展开 " + (rs.size() - 1) + " 条回复", 14, 0xFF5A665E, false);
                        expandRow.addView(expand);
                        expandRow.setOnClickListener(v -> {
                            boolean show = replyBox.getVisibility() != View.VISIBLE;
                            replyBox.setVisibility(show ? View.VISIBLE : View.GONE);
                            if (show) { replyBox.setAlpha(0f); replyBox.animate().alpha(1f).setDuration(180).start(); }
                            expand.setText(show ? "收起回复" : "展开 " + (rs.size() - 1) + " 条回复");
                        });
                        commentBox.addView(replyBox); commentBox.addView(expandRow);
                    }
                }
            }
            if (!tops.isEmpty()) {
                TextView end = tv("- 到底了 -", 13, SUB, false);
                end.setGravity(Gravity.CENTER); end.setPadding(0, dp(18), 0, dp(10));
                commentBox.addView(end);
            }
        };
        renderComments[0].run();
        ScrollView sv = scroll(body);
        sv.setLayoutParams(lp(-1, 0)); ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        sv.setPadding(0, 0, 0, dp(76)); sv.setClipToPadding(false); // 给悬浮底栏留位
        pageCol.addView(sv);
        FrameLayout bottomWrap = new FrameLayout(this);
        bottomWrap.setBackgroundColor(CARD);
        bottomWrap.setClipChildren(true); bottomWrap.setClipToPadding(true); // v94 morph 裁切，展开区不溢出到键盘上
        page.addView(bottomWrap, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        LinearLayout composerWrap = col();
        composerWrap.setClipChildren(true); composerWrap.setClipToPadding(true);
        bottomWrap.addView(composerWrap, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        // 底部栏（收起态）：说点什么 / 爱心+数字 / 星星+数字 / 评论+数字；点输入框展开抖音式大输入区
        LinearLayout bottom = row(); bottom.setBackgroundColor(CARD); bottom.setPadding(dp(12), dp(8), dp(8), dp(12));
        TextView sayPill = tv("说点什么", 15, SUB, false);
        sayPill.setSingleLine(true); sayPill.setMinWidth(dp(104));
        sayPill.setBackground(roundStroke(0xFFF7FAF7, 0xFFDCE8DC, 22)); sayPill.setElevation(0); sayPill.setPadding(dp(16), dp(11), dp(16), dp(11));
        LinearLayout.LayoutParams sayPillP = lp(0, -2); sayPillP.weight = 1; sayPill.setLayoutParams(sayPillP); bottom.addView(sayPill);
        final boolean[] liked = {p.liked}, faved = {p.faved};
        final int[] likeN = {p.likes}, favN = {p.favs};
        LinearLayout likeBox = row(); likeBox.setGravity(Gravity.CENTER); likeBox.setMinimumWidth(dp(58)); likeBox.setLayoutParams(lp(-2, dp(40)));
        IconView likeIcon = new IconView(this, "heart", liked[0] ? RED : INK); likeIcon.setState(liked[0] ? RED : INK, liked[0]);
        likeIcon.setLayoutParams(lp(dp(28), dp(28))); likeBox.addView(likeIcon);
        TextView likeNum = tv(fmtCount(likeN[0]), 15, liked[0] ? RED : INK, false); likeNum.setPadding(dp(3), 0, 0, 0); likeNum.setSingleLine(true); likeNum.setIncludeFontPadding(false); likeBox.addView(likeNum);
        likeBox.setOnClickListener(v -> {
            db.toggleLike(id, me()); liked[0] = !liked[0]; likeN[0] += liked[0] ? 1 : -1;
            likeIcon.setState(liked[0] ? RED : INK, liked[0]);
            likeNum.setText(fmtCount(likeN[0])); likeNum.setTextColor(liked[0] ? RED : INK);
            bounce(likeIcon);
            syncCardLikes(id, liked[0], likeN[0]); invalidateTabs(4);
        });
        LinearLayout favBox = row(); favBox.setGravity(Gravity.CENTER); favBox.setMinimumWidth(dp(58)); favBox.setLayoutParams(lp(-2, dp(40)));
        IconView favIcon = new IconView(this, "star", faved[0] ? 0xFFF5A623 : INK); favIcon.setState(faved[0] ? 0xFFF5A623 : INK, faved[0]);
        favIcon.setLayoutParams(lp(dp(28), dp(28))); favBox.addView(favIcon);
        TextView favNum = tv(fmtCount(favN[0]), 15, faved[0] ? 0xFFF5A623 : INK, false); favNum.setPadding(dp(3), 0, 0, 0); favNum.setSingleLine(true); favNum.setIncludeFontPadding(false); favBox.addView(favNum);
        favBox.setOnClickListener(v -> {
            db.toggleFav(id, me()); faved[0] = !faved[0]; favN[0] += faved[0] ? 1 : -1; invalidateTabs(4);
            favIcon.setState(faved[0] ? 0xFFF5A623 : INK, faved[0]);
            favNum.setText(fmtCount(favN[0])); favNum.setTextColor(faved[0] ? 0xFFF5A623 : INK);
            bounce(favIcon);
        });
        LinearLayout cmtBox = row(); cmtBox.setGravity(Gravity.CENTER); cmtBox.setMinimumWidth(dp(58)); cmtBox.setLayoutParams(lp(-2, dp(40)));
        IconView cmtIcon = new IconView(this, "chatbubble", INK); cmtIcon.setLayoutParams(lp(dp(28), dp(28))); cmtBox.addView(cmtIcon);
        TextView cmtNum = tv(fmtCount(db.commentCount(id)), 15, INK, false); cmtNum.setPadding(dp(3), 0, 0, 0); cmtNum.setSingleLine(true); cmtNum.setIncludeFontPadding(false); cmtBox.addView(cmtNum);
        bottom.addView(likeBox); bottom.addView(favBox); bottom.addView(cmtBox);
        bottomWrap.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        // 展开态（抖音式）：灰色圆角大输入框 + 工具栏（图片/@/语音/键盘/表情/定位）+ 发送胶囊
        LinearLayout composer = col(); composer.setBackgroundColor(CARD); composer.setElevation(0);
        composer.setPadding(dp(12), dp(10), dp(12), dp(2));
        composer.setVisibility(View.GONE);
        composer.setLayoutParams(lp(-1, -2)); // v93 根源：LinearLayout默认wrap_content，展开区只有半屏宽（真机视频）
        final String[] selectedLoc = {""};
        final boolean[] voiceMode = {false};
        // 已选照片/视频预览条
        HorizontalScrollView attachScroll = new HorizontalScrollView(this);
        attachScroll.setHorizontalScrollBarEnabled(false); attachScroll.setVerticalScrollBarEnabled(false);
        LinearLayout attachHolder = row();
        attachScroll.addView(attachHolder);
        attachScroll.setVisibility(View.GONE);
        composer.addView(attachScroll);
        // 已选地点标签
        LinearLayout locChip = row();
        locChip.setBackground(round(LIGHT, 16)); locChip.setPadding(dp(10), dp(5), dp(8), dp(5));
        IconView locPin = new IconView(this, "pin", GREEN); locPin.setLayoutParams(lp(dp(16), dp(16))); locChip.addView(locPin);
        TextView locText = tv("", 13, 0xFF1F7A4D, false); locText.setPadding(dp(4), 0, dp(4), 0); locChip.addView(locText);
        TextView locX = tv("✕", 12, SUB, false); locChip.addView(locX);
        LinearLayout.LayoutParams locChipP = lp(-2, -2); locChipP.setMargins(0, dp(6), 0, 0); locChip.setLayoutParams(locChipP);
        locChip.setVisibility(View.GONE);
        composer.addView(locChip);
        locX.setOnClickListener(v -> { resetComposerMorphLayout(); selectedLoc[0] = ""; locChip.setVisibility(View.GONE); });
        // 大输入框
        EditText say = input("有爱评论，说点儿好听的", true);
        sayRef[0] = say;
        say.setMinLines(2); say.setMaxLines(4);
        say.setBackground(round(0xFFF3F3F3, 14)); say.setPadding(dp(14), dp(12), dp(14), dp(12));
        say.setElevation(0); say.setStateListAnimator(null); // 评论输入框去阴影
        say.setTextSize(15);
        // 语音模式：按住说话（替换大输入框）
        TextView holdBtn = tv("按住 说话", 17, INK, true);
        holdBtn.setGravity(Gravity.CENTER);
        holdBtn.setBackground(roundStroke(0xFFF7FAF7, 0xFFDCE8DC, 16)); holdBtn.setPadding(dp(14), dp(13), dp(14), dp(13));
        holdBtn.setVisibility(View.GONE);
        // 输入框里不放语音图标：语音/打字切换在下面工具栏那排
        FrameLayout inputFrame = new FrameLayout(this);
        LinearLayout.LayoutParams frameP = lp(-1, -2); frameP.setMargins(0, dp(6), 0, 0); inputFrame.setLayoutParams(frameP);
        inputFrame.addView(say, new FrameLayout.LayoutParams(-1, -2));
        inputFrame.addView(holdBtn, new FrameLayout.LayoutParams(-1, -2));
        composer.addView(inputFrame);
        FrameLayout voiceToggle = new FrameLayout(this);
        View quickStrip = makeQuickEmojiStrip(say);
        quickStrip.setVisibility(View.GONE);
        // 工具栏（抖音式）：照片视频 / @ / 表情包 / 定位，右边直接发送；没有加号
        LinearLayout toolbar = row(); toolbar.setPadding(0, dp(2), 0, 0);
        String[] toolIcons = {"image", "at", "emoji", "pin"};
        final FrameLayout[] toolBoxes = new FrameLayout[toolIcons.length];
        // 语音/打字切换：统一走这里，避免语音模式残留、键盘与展开区重叠
        Runnable toTextMode = () -> {
            voiceMode[0] = false;
            holdBtn.setVisibility(View.GONE); say.setVisibility(View.VISIBLE);
            voiceToggle.removeAllViews();
            voiceToggle.addView(new IconView(this, "mic", 0xFF2B2B2B),
                new FrameLayout.LayoutParams(dp(27), dp(27), Gravity.CENTER));
        };
        Runnable toVoiceMode = () -> {
            voiceMode[0] = true;
            say.setVisibility(View.GONE); holdBtn.setVisibility(View.VISIBLE);
            voiceToggle.removeAllViews();
            voiceToggle.addView(new IconView(this, "keyboard", 0xFF2B2B2B),
                new FrameLayout.LayoutParams(dp(27), dp(27), Gravity.CENTER));
            if (emojiPanelRef[0] != null) { emojiPanelRef[0].setVisibility(View.GONE); activeEmojiPanel = null; }
            quickStrip.setVisibility(View.GONE);
            hideKeyboard(say);
        };
        voiceToggle.setOnClickListener(v -> {
            resetComposerMorphLayout();
            if (voiceMode[0]) { toTextMode.run(); focusSay(say); }
            else toVoiceMode.run();
        });
        for (int i = 0; i < toolIcons.length; i++) {
            FrameLayout box = new FrameLayout(this);
            IconView iv = new IconView(this, toolIcons[i], 0xFF2B2B2B);
            box.addView(iv, new FrameLayout.LayoutParams(dp(27), dp(27), Gravity.CENTER));
            box.setLayoutParams(lp(dp(46), dp(42)));
            toolBoxes[i] = box;
            toolbar.addView(box);
            final String tool = toolIcons[i];
            box.setOnClickListener(v -> {
                resetComposerMorphLayout(); // v94 工具动作前先定格全高，面板/选图不受 morph 高度约束
                if (tool.equals("image")) {
                    toTextMode.run();
                    pickCommentMedia();
                } else if (tool.equals("at")) {
                    toTextMode.run();
                    showMentionPicker(say);
                } else if (tool.equals("emoji")) {
                    toTextMode.run();
                    toggleEmojiPanel(emojiPanelRef[0], say);
                    quickStrip.setVisibility(emojiPanelRef[0] != null && emojiPanelRef[0].getVisibility() == View.VISIBLE
                        ? View.GONE : View.VISIBLE);
                } else if (tool.equals("pin")) {
                    showLocationPicker(loc -> {
                        selectedLoc[0] = loc;
                        locText.setText(loc);
                        locChip.setVisibility(loc.isEmpty() ? View.GONE : View.VISIBLE);
                        if (!voiceMode[0]) focusSay(say);
                    });
                }
            });
        }
        // 语音输入图标在工具栏这排：点一下变长按语音、图标变打字，再点切回打字
        voiceToggle.addView(new IconView(this, "mic", 0xFF2B2B2B),
            new FrameLayout.LayoutParams(dp(27), dp(27), Gravity.CENTER));
        voiceToggle.setLayoutParams(lp(dp(46), dp(42)));
        toolbar.addView(voiceToggle);
        View toolSpacer = new View(this);
        LinearLayout.LayoutParams tsp = lp(0, 1); tsp.weight = 1; toolSpacer.setLayoutParams(tsp);
        toolbar.addView(toolSpacer);
        TextView send = sendCapsule();
        send.setBackground(round(0xFF178A50, 18));
        send.setLayoutParams(lp(dp(64), dp(38)));
        toolbar.addView(send);
        composer.addView(toolbar);
        // 评论展开区底下不再放一排常用表情（功能需求去掉）；表情从工具栏表情图标打开面板选。
        // quickStrip 不挂到界面上，下面显隐切换对它无副作用。
        composerWrap.addView(composer);

        // 发送（文字和/或照片视频，带地点与回复楼层）
        final Runnable[] refreshSend = new Runnable[1];
        refreshSend[0] = () -> {
            boolean has = !say.getText().toString().trim().isEmpty() || !pendingCommentMedia.isEmpty();
            send.setAlpha(has ? 1f : 0.75f);
        };
        Runnable sendComment = () -> {
            String s = say.getText().toString().trim();
            if (s.isEmpty() && pendingCommentMedia.isEmpty()) return;
            if (!loggedIn()) { showLogin(); return; }
            if (db.isSanctioned(me())) { toast(db.sanctionText(me()) + "，暂时不能评论"); return; }
            String media = String.join("\n", pendingCommentMedia);
            db.addComment(id, me(), s, false, replyTo[0], selectedLoc[0], media, 0, replyName[0]);
            pendingCommentMedia.clear(); pendingCommentMediaRefresh = null;
            pendingScrolls = captureScrolls(overlays.peek()); popOverlay(); detailNoSlide = true; showDetail(id);
        };
        send.setOnClickListener(v -> sendComment.run());
        say.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { refreshSend[0].run(); }
            public void afterTextChanged(Editable s) {}
        });
        // 已选媒体预览渲染（选图回来后刷新）
        pendingCommentMedia.clear();
        pendingCommentMediaRefresh = () -> {
            resetComposerMorphLayout(); // 附件条改变展开区高度，morph 旧高度差作废
            attachHolder.removeAllViews();
            for (int i = 0; i < pendingCommentMedia.size(); i++) {
                final int idx = i;
                String path = pendingCommentMedia.get(i);
                FrameLayout cell = new FrameLayout(this);
                LinearLayout.LayoutParams cellP = lp(dp(66), dp(66)); cellP.setMargins(0, 0, dp(8), dp(2)); cell.setLayoutParams(cellP);
                if (isVideoPath(path)) {
                    ImageView vf = mediaThumb(path, 66);
                    vf.setOutlineProvider(new ViewOutlineProvider() {
                        public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10)); }
                    });
                    vf.setClipToOutline(true);
                    cell.addView(vf, new FrameLayout.LayoutParams(-1, -1));
                } else {
                    ImageView iv = mediaThumb(path, 66);
                    iv.setOutlineProvider(new ViewOutlineProvider() {
                        public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10)); }
                    });
                    iv.setClipToOutline(true);
                    cell.addView(iv, new FrameLayout.LayoutParams(-1, -1));
                }
                TextView x = tv("✕", 11, 0xFFFFFFFF, true); x.setGravity(Gravity.CENTER);
                GradientDrawable xg = new GradientDrawable(); xg.setShape(GradientDrawable.OVAL); xg.setColor(0x99000000);
                x.setBackground(xg);
                FrameLayout.LayoutParams xP = new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP | Gravity.END);
                cell.addView(x, xP);
                x.setOnClickListener(v -> {
                    if (idx < pendingCommentMedia.size()) pendingCommentMedia.remove(idx);
                    if (pendingCommentMediaRefresh != null) pendingCommentMediaRefresh.run();
                });
                attachHolder.addView(cell);
            }
            attachScroll.setVisibility(pendingCommentMedia.isEmpty() ? View.GONE : View.VISIBLE);
            refreshSend[0].run();
        };
        refreshSend[0].run();

        // 展开/收起输入区
        View emojiPanel = makeEmojiPanel(say, sendComment);
        emojiPanelRef[0] = emojiPanel;
        composerWrap.addView(emojiPanel);
        // v92 用户澄清（真机视频）：评论区点输入框出键盘→点表情出表情面板→
        // 再点输入框，表情面板应该消失、键盘出现，动画丝滑自然不卡顿延迟闪动。
        // v91 把这一步做反了（点输入框只放光标、键盘不升）。现在与私信/转发
        // 输入框同一做法：点输入框走 swapPanelToKeyboard 等高同步换位——面板
        // 高度恒为键盘目标高减键盘当前占用高，两者之和不变，输入区全程不动，
        // 表情随键盘升起逐帧收起，不叠高、不跳变。表情打开期间 showSoftInputOnFocus
        // 仍关着（防系统自己升键盘与面板叠高），换位时 swapPanelToKeyboard 恢复
        // 并同帧 showSoftInput，不再 post 到下一帧造成延迟感。
        say.setOnClickListener(v -> {
            if (emojiPanel.getVisibility() == View.VISIBLE) swapPanelToKeyboard(emojiPanel, say);
        });
        final boolean[] composerKeyboardSeen = {false};
        final boolean[] closeWithoutHide = {false}; // 键盘已在收起时不再重复 hideSoftInput，避免 IME 重启闪烁
        // v94 关闭 morph 落完的原子收尾：容器高度已 exactly 等于底栏高、
        // 顶边已与底栏顶对齐，这一帧换底栏零跳变、零残留输入框。
        Runnable finishCloseMorph = () -> {
            resetComposerMorphLayout();
            composer.animate().cancel();
            composer.setAlpha(1f); composer.setTranslationY(0);
            composer.setVisibility(View.GONE);
            cancelPanelSwap(emojiPanel);
            emojiPanel.setVisibility(View.GONE); activeEmojiPanel = null;
            quickStrip.setVisibility(View.GONE);
            toTextMode.run(); // 复位打字模式，下次打开不残留按住说话
            bottom.setVisibility(View.VISIBLE);
            composerKeyboardSeen[0] = false;
            if (activeComposerPanel == composer) activeComposerPanel = null;
        };
        Runnable closeComposer = () -> {
            // 关闭 morph 进行中：键盘还在落就等它落完（syncComposerOpening
            // 在 imeHidden≈0 同帧 finishCloseMorph），已落完立刻收尾，
            // 不再像旧版等 onEnd 后输入框残留数帧才换底栏。
            if (composerClosingSync && composerMorphWrap == bottomWrap) {
                if (imeHiddenPx <= dp(40)) {
                    finishCloseMorph.run();
                    if (!closeWithoutHide[0]) hideKeyboard(say);
                    closeWithoutHide[0] = false;
                } else {
                    composerKeyboardSeen[0] = true;
                    hideKeyboard(say);
                }
                return;
            }
            // 键盘在场：只收键盘，keyboardClosingListener 第一帧启动关闭
            // morph（容器随键盘下落同步变矮），落完自动换底栏。
            if (composer.getVisibility() == View.VISIBLE && keyboardUp && imeHiddenPx > dp(40)
                    && emojiPanel.getVisibility() != View.VISIBLE && !voiceMode[0]
                    && !closeWithoutHide[0]) {
                composerKeyboardSeen[0] = true;
                hideKeyboard(say);
                return;
            }
            if (composer.getVisibility() != View.VISIBLE) {
                resetComposerMorphLayout();
                bottom.setVisibility(View.VISIBLE);
                return;
            }
            finishCloseMorph.run();
            if (!closeWithoutHide[0]) hideKeyboard(say);
            closeWithoutHide[0] = false;
        };
        Runnable openComposer = () -> {
            // 同一帧原子切换：底栏消失、展开区出现。高度 morph 由
            // openTextComposer 在同一调用栈内预置，首帧容器只有底栏高。
            resetComposerMorphLayout();
            composer.animate().cancel();
            composer.setAlpha(1f); composer.setTranslationY(0);
            bottom.setVisibility(View.GONE);
            composer.setVisibility(View.VISIBLE);
            composerKeyboardSeen[0] = keyboardUp;
            activeComposerPanel = composer; activeComposerPage = page; activeComposerClose = closeComposer;
            activeComposerBottom = bottom;
            if (!voiceMode[0] && emojiPanel.getVisibility() != View.VISIBLE) {
                if (quickStrip.getTag() instanceof Runnable) ((Runnable) quickStrip.getTag()).run();
                quickStrip.setVisibility(View.VISIBLE);
            } else {
                quickStrip.setVisibility(View.GONE);
            }
        };
        // 头像旁胶囊/底部说点什么：打开并切回打字模式弹键盘（已展开时也有效，不再像没反应）
        Runnable openTextComposer = () -> {
            toTextMode.run();
            if (composer.getVisibility() == View.VISIBLE && emojiPanel.getVisibility() == View.VISIBLE) {
                // 已展开且表情面板开着：等高同步换回键盘，不瞬间 GONE 跳变
                composerKeyboardSeen[0] = true;
                toggleEmojiPanel(emojiPanel, say);
                return;
            }
            if (emojiPanel.getVisibility() == View.VISIBLE) { cancelPanelSwap(emojiPanel); emojiPanel.setVisibility(View.GONE); activeEmojiPanel = null; }
            // 关闭 morph 途中又点开：同一 morph 原地反向打开，高度从当前
            // 进度随键盘升起继续长，不定格跳高、不闪。
            if (composerClosingSync && composerMorphWrap == bottomWrap) {
                composerClosingSync = false; composerMorphFinishClose = null;
                composerKeyboardSeen[0] = true;
                activeComposerPanel = composer; activeComposerPage = page;
                activeComposerClose = closeComposer; activeComposerBottom = bottom;
                quickStrip.setVisibility(View.VISIBLE);
                syncComposerOpening();
                focusSay(say);
                return;
            }
            boolean wasVisible = composer.getVisibility() == View.VISIBLE;
            openComposer.run();
            composerKeyboardSeen[0] = true; // 打字模式打开即预期键盘升起，收键盘时能立刻收展开区
            if (!wasVisible && imeHiddenPx < dp(40)) {
                // v94 打开 morph（真机逐帧根源重做）：旧版 translationY 把
                // 展开区沉到键盘后，打开先只露输入框、工具栏与键盘叠加，
                // 键盘升起后又整块跳到键盘上方。现同一调用栈内把底部容器
                // 高度预置为底栏高、展开区顶对齐并裁切，容器底边贴键盘顶，
                // 高度随 IME 进度长到展开区全高，工具栏逐帧露出。
                int screenW = getResources().getDisplayMetrics().widthPixels;
                bottom.measure(View.MeasureSpec.makeMeasureSpec(screenW, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                composer.measure(View.MeasureSpec.makeMeasureSpec(screenW, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                int bottomH = bottom.getMeasuredHeight();
                if (bottomH < dp(30)) bottomH = dp(64);
                int shift = Math.max(0, composer.getMeasuredHeight() - bottomH);
                if (shift > 0) {
                    composerOpenView = composer; composerOpenShift = shift;
                    composerMorphBaseH = bottomH;
                    composerOpenTarget = imeHeightPx > dp(120) ? imeHeightPx : dp(300);
                    composerOpening = true; composerClosingSync = false;
                    composerMorphWrap = bottomWrap; composerMorphInner = composerWrap;
                    composerMorphBottom = bottom; composerMorphFinishClose = null;
                    FrameLayout.LayoutParams innerP = (FrameLayout.LayoutParams) composerWrap.getLayoutParams();
                    innerP.height = bottomH + shift; innerP.gravity = Gravity.TOP;
                    composerWrap.setLayoutParams(innerP);
                    syncComposerOpening();
                    // 兜底：键盘没升起时容器高度平滑长满，不悬在裁切状态
                    new android.os.Handler().postDelayed(() -> {
                        if (composerOpening && !composerClosingSync && composerMorphWrap == bottomWrap
                                && imeHiddenPx < dp(40)) {
                            int from = bottomWrap.getHeight();
                            int to = composerMorphBaseH + composerOpenShift;
                            android.animation.ValueAnimator anim =
                                android.animation.ValueAnimator.ofInt(from, to);
                            composerMorphAnim = anim;
                            anim.setDuration(260);
                            anim.setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f));
                            anim.addUpdateListener(a -> {
                                ViewGroup.LayoutParams wp = bottomWrap.getLayoutParams();
                                wp.height = (Integer) a.getAnimatedValue();
                                bottomWrap.setLayoutParams(wp);
                            });
                            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                                @Override public void onAnimationEnd(android.animation.Animator a) {
                                    if (composerMorphAnim == anim) resetComposerMorphLayout();
                                }
                            });
                            anim.start();
                        }
                    }, 800);
                }
            }
            focusSay(say);
        };
        say.setTag(openTextComposer);
        activeComposerOpen = openTextComposer;
        activeComposerPage = page; activeComposerClose = closeComposer; activeComposerBottom = bottom;
        activeComposerVoice = () -> {
            if (overlays.isEmpty() || overlays.peek() != page) return;
            if (emojiPanel.getVisibility() == View.VISIBLE) panelOut(emojiPanel);
            toVoiceMode.run();
            openComposer.run();
        };
        sayPill.setOnClickListener(v -> openTextComposer.run());
        cmtBox.setOnClickListener(v -> openTextComposer.run());
        keyboardListener = () -> {
            boolean show = composer.getVisibility() == View.VISIBLE && !voiceMode[0]
                && emojiPanel.getVisibility() != View.VISIBLE
                && !overlays.isEmpty() && overlays.peek() == page;
            // 键盘升降途中不再重建快捷表情条（高度变化会让展开区跳动闪烁），只在显隐变化时切换
            int want = show ? View.VISIBLE : View.GONE;
            if (quickStrip.getVisibility() != want) quickStrip.setVisibility(want);
            if (keyboardUp) {
                if (composer.getVisibility() == View.VISIBLE && !voiceMode[0]) composerKeyboardSeen[0] = true;
                // 关闭 morph 途中键盘又升起：同一 morph 原地反向打开
                if (composerClosingSync) {
                    composerClosingSync = false; composerMorphFinishClose = null;
                    syncComposerOpening();
                }
                return;
            }
            // 点键盘右上向下箭头收键盘：关闭 morph 已在收起第一帧启动，
            // 这里只兜底 morph 没启动/没落完的情况。表情面板/@选人/选地点/
            // 选照片视频/语音模式时收键盘不触发（那些是主动切换）。
            if (!composerKeyboardSeen[0] || suppressComposerKeyboardClose) return;
            if (composer.getVisibility() != View.VISIBLE || voiceMode[0]) return;
            if (emojiPanel.getVisibility() == View.VISIBLE) return;
            if (overlays.isEmpty() || overlays.peek() != page) return;
            composerKeyboardSeen[0] = false;
            closeWithoutHide[0] = true;
            closeComposer.run();
        };
        // v94 关闭 morph：键盘收起第一帧就启动，容器高度随 imeHiddenPx
        // 同步变矮、底边贴键盘顶，工具栏被容器底边逐帧裁掉，落完同帧
        // 换底栏。旧版展开区靠 translation 沉到键盘后、落完还残留输入框
        // 数帧等 onEnd 才换底栏，就是真机视频里的重影叠加。
        keyboardClosingListener = () -> {
            if (composer.getVisibility() != View.VISIBLE || voiceMode[0]) return;
            if (emojiPanel.getVisibility() == View.VISIBLE) return;
            if (suppressComposerKeyboardClose) return; // 选照片视频等主动切换不收展开区
            if (overlays.isEmpty() || overlays.peek() != page) return;
            if (composerClosingSync && composerMorphWrap == bottomWrap) return;
            int screenW = getResources().getDisplayMetrics().widthPixels;
            bottom.measure(View.MeasureSpec.makeMeasureSpec(screenW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            composer.measure(View.MeasureSpec.makeMeasureSpec(screenW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int bottomH = bottom.getMeasuredHeight();
            if (bottomH < dp(30)) bottomH = dp(64);
            int composerH = composer.getMeasuredHeight();
            int shift = Math.max(0, composerH - bottomH);
            if (shift <= 0) return;
            composerOpenView = composer; composerOpenShift = shift;
            composerMorphBaseH = bottomH;
            composerOpenTarget = Math.max(imeHiddenPx,
                imeHeightPx > dp(120) ? imeHeightPx : dp(300));
            composerOpening = true; composerClosingSync = true;
            composerMorphWrap = bottomWrap; composerMorphInner = composerWrap;
            composerMorphBottom = bottom; composerMorphFinishClose = finishCloseMorph;
            FrameLayout.LayoutParams innerP = (FrameLayout.LayoutParams) composerWrap.getLayoutParams();
            innerP.height = bottomH + shift; innerP.gravity = Gravity.TOP;
            composerWrap.setLayoutParams(innerP);
            syncComposerOpening();
            // 兜底：键盘没落下（异常/被重新升起）时定格全高，不悬在裁切状态
            new android.os.Handler().postDelayed(() -> {
                if (composerClosingSync && composerMorphWrap == bottomWrap && imeHiddenPx > dp(40)) {
                    resetComposerMorphLayout();
                    composerKeyboardSeen[0] = true;
                }
            }, 1000);
        };
        // 语音评论：按住说话，松手发送，上滑取消
        final android.media.MediaRecorder[] cRecorder = new android.media.MediaRecorder[1];
        final String[] cRecPath = {null};
        final long[] cRecStart = {0};
        final boolean[] cRecCancel = {false};
        holdBtn.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (!loggedIn()) { showLogin(); return true; }
                    if (db.isSanctioned(me())) { toast(db.sanctionText(me()) + "，暂时不能评论"); return true; }
                    if (!say.getText().toString().trim().isEmpty() || !pendingCommentMedia.isEmpty()) {
                        toast("先发送或清空上面的内容，再发语音"); return true;
                    }
                    if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 4201);
                        toast("先允许录音权限，再按住说话");
                        return true;
                    }
                    try {
                        java.io.File dir = new java.io.File(getFilesDir(), "voice"); dir.mkdirs();
                        java.io.File f = new java.io.File(dir, "comment_" + System.currentTimeMillis() + ".m4a");
                        cRecPath[0] = f.getAbsolutePath();
                        android.media.MediaRecorder mr = new android.media.MediaRecorder();
                        mr.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);
                        mr.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4);
                        mr.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);
                        mr.setAudioEncodingBitRate(64000);
                        mr.setAudioSamplingRate(44100);
                        mr.setOutputFile(cRecPath[0]);
                        mr.prepare(); mr.start();
                        cRecorder[0] = mr; cRecStart[0] = System.currentTimeMillis(); cRecCancel[0] = false;
                        holdBtn.setText("松开 发送，上滑取消");
                        holdBtn.setBackground(round(0xFFDCE8DC, 16));
                        startVoiceOverlay();
                        vibrate();
                    } catch (Exception ex) {
                        toast("录音没启动起来"); cRecorder[0] = null;
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (cRecorder[0] != null) {
                        boolean cancel = updateVoiceSlide(e.getY() - holdBtn.getHeight() / 2f);
                        if (cancel != cRecCancel[0]) {
                            cRecCancel[0] = cancel;
                            holdBtn.setText(cancel ? "松开手指，取消发送" : "松开 发送，上滑取消");
                            holdBtn.setBackground(round(cancel ? 0xFFF6D9D9 : 0xFFDCE8DC, 16));
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                    holdBtn.setText("按住 说话");
                    holdBtn.setBackground(roundStroke(0xFFF7FAF7, 0xFFDCE8DC, 16));
                    if (cRecorder[0] != null) {
                        long durMs = System.currentTimeMillis() - cRecStart[0];
                        boolean cancel = cRecCancel[0] || e.getActionMasked() == MotionEvent.ACTION_CANCEL;
                        int mode = cancel ? 0 : durMs < 800 ? 2 : 1;
                        // 松手第一帧先变形退场，录音停止放后台，不卡动画（v64）
                        finishVoiceOverlay(mode);
                        final android.media.MediaRecorder mr = cRecorder[0];
                        final String path = cRecPath[0];
                        final long replyId = replyTo[0];
                        final String replyWho = replyName[0];
                        final String loc = selectedLoc[0];
                        cRecorder[0] = null;
                        new Thread(() -> {
                            try { mr.stop(); } catch (Exception ignored) {}
                            try { mr.release(); } catch (Exception ignored) {}
                            if (mode != 1) {
                                if (path != null) new java.io.File(path).delete();
                                return;
                            }
                            runOnUiThread(() -> {
                                int dur = (int) Math.max(1, Math.round(durMs / 1000.0));
                                db.addComment(id, me(), "", false, replyId, loc, path, dur, replyWho);
                                pendingCommentMedia.clear(); pendingCommentMediaRefresh = null;
                                if (!overlays.isEmpty() && overlays.peek() == page) {
                                    pendingScrolls = captureScrolls(overlays.peek()); popOverlay(); detailNoSlide = true; showDetail(id);
                                }
                            });
                        }).start();
                    } else stopVoiceOverlay();
                    return true;
            }
            return false;
        });
        pushDetailPage(page);
    }


    // 表情面板（网页版式）：分类标签 + 网格表情，点选插入输入框光标处，可连续选；再点图标/点输入框切回键盘
    static final String[][] EMOJI_CATS = {
        {"常用", "😀 😁 😂 🤣 😊 😍 😘 😎 🤔 😅 😭 😡 👍 👏 🙏 ❤️ 🔥 🎉"},
        {"笑脸", "😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🥸 🤩 🥳 😏 😒 😞 😔 😟 😕 🙁 ☹️ 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🤭 🤫 🤥 😶 😐 😑 😬 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕"},
        {"手势", "👍 👎 👌 🤌 🤏 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ ✋ 🤚 🖐️ 🖖 👋 🤝 🙏 ✍️ 💪 🦾 🖕 👊 ✊ 🤛 🤜 👏 🙌 👐 🤲 🤳 💅 🤳"},
        {"爱心", "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 ♥️ 💌 💋"},
        {"其他", "🔥 ✨ ⭐ 🌟 💫 🎉 🎊 🎁 🏆 ⚽ 🏀 🎮 🎧 🎵 🎶 📚 ✏️ 📌 📍 🍚 🍜 🍔 🍟 🍕 🧋 ☕ 🍺 🌙 ☀️ 🌈 🐱 🐶 🐼 🐰 🌸 🌻 🍀"},
    };

    void insertAtCursor(EditText target, String text) {
        if (target == null) return;
        int start = Math.max(0, target.getSelectionStart());
        int end = Math.max(start, target.getSelectionEnd());
        target.getText().replace(start, end, text);
        target.setSelection(start + text.length());
    }

    void deleteBeforeCursor(EditText target) {
        if (target == null) return;
        int start = target.getSelectionStart(), end = target.getSelectionEnd();
        if (start < 0) return;
        if (end > start) { target.getText().delete(start, end); target.setSelection(start); return; }
        if (start == 0) return;
        int prev = Character.offsetByCodePoints(target.getText(), start, -1);
        target.getText().delete(prev, start);
        target.setSelection(prev);
    }

    void hideKeyboard(View v) {
        android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && v != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    // 点表情图标：键盘与表情面板等高同步换位（v66 根源修复）。
    // 旧版 panelIn/panelOut 用 translationY 自行滑入滑出（320/260ms），同时键盘
    // adjustResize 又在升降改窗口高度：面板一 VISIBLE 就整高 300dp 参与布局，
    // 与还没落完/正在升起的键盘双份占高，输入区被顶到屏幕上部，面板半透明
    // 滑出层与键盘同屏重叠，就是视频里的割裂重影；两套动画时长/曲线不同步，
    // 面板高度（300dp）与键盘高度也不等，换位结束输入区还要再跳一截。
    // 新做法只有一个驱动量 imeHiddenPx（键盘当前实际占用高度）：面板高度恒为
    // imeHeightPx-imeHiddenPx，两者之和不变，输入区全程不动；面板内容顶对齐、
    // 底部裁切，随键盘退场逐帧露出/随键盘升起逐帧收起，无重叠、无跳变。
    void setPanelHeight(View panel, int h, int target) {
        ViewGroup.LayoutParams lp = panel.getLayoutParams();
        if (lp != null && lp.height != h) { lp.height = h; panel.setLayoutParams(lp); }
        View scroll = emojiPanelScrolls.get(panel);
        if (scroll != null) {
            ViewGroup.LayoutParams sp = scroll.getLayoutParams();
            if (sp != null && sp.height != target) { sp.height = target; scroll.setLayoutParams(sp); }
        }
        View actions = emojiPanelActions.get(panel);
        // 删除/发送锚在面板原底部：换位时保持原位被裁切，不随面板底边上浮飘移
        if (actions != null) actions.setTranslationY(Math.max(0, target - h));
    }
    void cancelPanelSwap(View panel) {
        panelAnimGen++;
        if (panelSwapPanel == panel) {
            panelSwapping = false; panelSwapPanel = null;
            if (panelSwapAnim != null) { panelSwapAnim.cancel(); panelSwapAnim = null; }
        }
    }
    void finishPanelSwapIfSettled() {
        if (!panelSwapping || panelSwapPanel == null) return;
        View panel = panelSwapPanel;
        if (panelSwapToEmoji && imeHiddenPx < dp(40)) {
            setPanelHeight(panel, panelSwapTarget, panelSwapTarget);
            panelSwapping = false; panelSwapPanel = null;
        } else if (!panelSwapToEmoji && imeHiddenPx > dp(120)) {
            panel.setVisibility(View.GONE);
            setPanelHeight(panel, panelSwapTarget, panelSwapTarget);
            panelSwapping = false; panelSwapPanel = null;
            if (keyboardListener != null) keyboardListener.run();
        }
    }
    void syncPanelSwap() {
        if (!panelSwapping || panelSwapPanel == null) return;
        View panel = panelSwapPanel;
        if (panel.getVisibility() != View.VISIBLE) { panelSwapping = false; panelSwapPanel = null; return; }
        int h = Math.max(0, Math.min(panelSwapTarget, panelSwapTarget - imeHiddenPx));
        setPanelHeight(panel, h, panelSwapTarget);
        if (panelSwapToEmoji && imeHiddenPx <= dp(2)) {
            setPanelHeight(panel, panelSwapTarget, panelSwapTarget);
            panelSwapping = false; panelSwapPanel = null;
        } else if (!panelSwapToEmoji && imeHiddenPx >= panelSwapTarget - dp(2)) {
            panel.setVisibility(View.GONE);
            setPanelHeight(panel, panelSwapTarget, panelSwapTarget);
            panelSwapping = false; panelSwapPanel = null;
            if (keyboardListener != null) keyboardListener.run();
        }
    }
    // 无键盘参与时（语音模式点表情/点空白收面板）按高度动画展开收起，输入区平滑移动
    void animatePanelHeight(View panel, int from, int to, Runnable done) {
        final int gen = ++panelAnimGen;
        if (panelSwapAnim != null) panelSwapAnim.cancel();
        int target = Math.max(from, to);
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofInt(from, to);
        panelSwapAnim = anim;
        anim.setDuration(280);
        anim.setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f));
        anim.addUpdateListener(a -> setPanelHeight(panel, (Integer) a.getAnimatedValue(), target));
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(android.animation.Animator a) {
                // 被新动画取消时旧收尾绝不能执行，否则刚打开的面板会被旧 done 藏掉闪一下
                if (panelAnimGen == gen) panelAnimGen++;
            }
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (panelAnimGen != gen) return;
                if (panelSwapAnim == anim) panelSwapAnim = null;
                setPanelHeight(panel, to, target);
                if (done != null) done.run();
            }
        });
        anim.start();
    }
    // v87 面板互切：旧面板必须同帧消失。旧版 panelOut 异步高度动画收起（280ms），
    // 新面板同时展开，两块面板在纵向布局里叠高同屏（测试截图：加号网格下面
    // 又叠一整块表情面板）。互切时旧面板直接 GONE，新面板从旧面板当前高度
    // 动画到目标高，输入栏不跳、不叠。
    int hidePanelInstant(View panel) {
        if (panel == null || panel.getVisibility() != View.VISIBLE) return 0;
        int h = panel.getHeight();
        cancelPanelSwap(panel);
        // v91：面板被同帧藏掉后恢复输入框点按升键盘（互切到表情时
        // swapPanelToEmoji 会再关掉，顺序在后不受影响）
        EditText pt = panelInputTargets.get(panel);
        if (pt != null) pt.setShowSoftInputOnFocus(true);
        panel.animate().cancel();
        panel.setVisibility(View.GONE);
        if (activeEmojiPanel == panel) activeEmojiPanel = null;
        if (activePlusPanel == panel) activePlusPanel = null;
        return h;
    }
    void swapPanelToEmoji(View panel, EditText target) { swapPanelToEmoji(panel, target, 0); }
    void swapPanelToEmoji(View panel, EditText target, int startH) {
        if (panel.getTag() instanceof Runnable) ((Runnable) panel.getTag()).run();
        activeEmojiPanel = panel;
        // v91：表情面板打开期间点输入框不升键盘（只放光标），防键盘与
        // 面板叠高（真机测试截图：面板整高在上、键盘在下同屏）
        panelInputTargets.put(panel, target);
        if (target != null) target.setShowSoftInputOnFocus(false);
        panel.animate().cancel(); panel.setAlpha(1f); panel.setTranslationY(0);
        int targetH = imeHeightPx > dp(120) ? imeHeightPx : dp(300);
        panelSwapPanel = panel; panelSwapTarget = targetH;
        panelSwapToEmoji = true;
        if (imeHiddenPx > dp(40)) {
            // 键盘在场：面板从 0 高随键盘退场逐帧长到等高，输入区不动
            panelSwapping = true;
            setPanelHeight(panel, Math.max(0, targetH - imeHiddenPx), targetH);
            panel.setVisibility(View.VISIBLE);
            hideKeyboard(target);
            // 不再 requestFocus：焦点本就在输入框，重新请求会让 IME 误以为要再升起与收起打架闪烁
            // 兜底：键盘没落下（异常）时再收一次，仍不行直接定高，不悬在半途
            new android.os.Handler().postDelayed(() -> {
                if (panelSwapping && panelSwapPanel == panel && panelSwapToEmoji) {
                    hideKeyboard(target);
                    new android.os.Handler().postDelayed(() -> {
                        if (panelSwapping && panelSwapPanel == panel && panelSwapToEmoji) {
                            setPanelHeight(panel, panelSwapTarget, panelSwapTarget);
                            panelSwapping = false; panelSwapPanel = null;
                        }
                    }, 500);
                }
            }, 700);
        } else {
            // 键盘不在场：面板高度动画展开，输入区随之平滑上移；
            // 从加号面板互切过来时 startH=加号面板高，同帧接替不跳
            panelSwapping = false;
            int fromH = Math.max(0, Math.min(startH, targetH));
            setPanelHeight(panel, fromH, targetH);
            panel.setVisibility(View.VISIBLE);
            hideKeyboard(target);
            animatePanelHeight(panel, fromH, targetH, null);
        }
    }
    void swapPanelToKeyboard(View panel, EditText target) {
        // 已在换回键盘途中又点输入框/图标：不重复触发，防键盘升降打架闪动
        if (panelSwapping && panelSwapPanel == panel && !panelSwapToEmoji) return;
        if (activeEmojiPanel == panel) activeEmojiPanel = null;
        // v91：切回键盘恢复输入框点按升键盘
        panelInputTargets.put(panel, target);
        if (target != null) target.setShowSoftInputOnFocus(true);
        panel.animate().cancel(); panel.setAlpha(1f); panel.setTranslationY(0);
        // 换位途中反向时沿用原目标高（当前高度只是中间值，用它会跳变）
        int curH = (panelSwapping && panelSwapPanel == panel && panelSwapTarget > 0)
            ? panelSwapTarget
            : (panel.getHeight() > 0 ? panel.getHeight()
                : (imeHeightPx > dp(120) ? imeHeightPx : dp(300)));
        panelSwapPanel = panel; panelSwapTarget = curH;
        panelSwapToEmoji = false; panelSwapping = true;
        setPanelHeight(panel, Math.max(0, curH - imeHiddenPx), curH);
        // v92 同帧升键盘：换位时输入框已布局好，不走 focusSay 的 post 下一帧，
        // 点下去键盘立刻开始升起、面板同帧开始收，没有一帧延迟的卡顿感。
        if (target != null && target.isShown()) {
            target.requestFocus();
            android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(target,
                android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        } else focusSay(target);
        syncPanelSwap();
        // 兜底：键盘没升起（焦点异常）时面板高度动画收起，不悬在半途重影
        new android.os.Handler().postDelayed(() -> {
            if (panelSwapping && panelSwapPanel == panel && !panelSwapToEmoji
                    && imeHiddenPx < dp(40)) {
                panelSwapping = false; panelSwapPanel = null;
                int from = panel.getHeight();
                animatePanelHeight(panel, from, 0, () -> {
                    panel.setVisibility(View.GONE);
                    setPanelHeight(panel, curH, curH);
                });
            }
        }, 800);
    }
    void panelIn(View panel) { panelIn(panel, 0); }
    void panelIn(View panel, int startH) {
        // 加号等非表情面板：键盘在场时同样同步换位，不再 translation 滑入重叠；
        // 无键盘时高度动画展开。面板内容顶对齐裁切（plusPanel 为 LinearLayout）。
        // v74 紧凑：目标高=内容自然高（两行网格约206dp），不再按键盘高（约300dp+）
        // 占位——旧版网格下面留近百dp空白。键盘更高时换位中输入栏随键盘退场
        // 平滑下移一截再被面板顶住，连续无跳变（syncPanelSwap 同一公式）。
        panel.animate().cancel(); panel.setAlpha(1f); panel.setTranslationY(0);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        panel.measure(View.MeasureSpec.makeMeasureSpec(screenW, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int naturalH = panel.getMeasuredHeight();
        int targetH = naturalH > dp(80) ? naturalH : dp(206);
        panelSwapPanel = panel; panelSwapTarget = targetH; panelSwapToEmoji = true;
        if (imeHiddenPx > dp(40)) {
            panelSwapping = true;
            setPanelHeight(panel, Math.max(0, targetH - imeHiddenPx), targetH);
            panel.setVisibility(View.VISIBLE);
        } else {
            panelSwapping = false;
            int fromH = Math.max(0, Math.min(startH, targetH));
            setPanelHeight(panel, fromH, targetH);
            panel.setVisibility(View.VISIBLE);
            animatePanelHeight(panel, fromH, targetH, null);
        }
    }
    void panelOut(View panel) {
        if (panel == null || panel.getVisibility() != View.VISIBLE) return;
        cancelPanelSwap(panel);
        // v91：面板收起后恢复输入框点按升键盘
        EditText pt = panelInputTargets.get(panel);
        if (pt != null) pt.setShowSoftInputOnFocus(true);
        if (imeHiddenPx > dp(40)) { panel.setVisibility(View.GONE); return; }
        panel.animate().cancel(); panel.setAlpha(1f); panel.setTranslationY(0);
        int from = panel.getHeight() > 0 ? panel.getHeight() : dp(300);
        animatePanelHeight(panel, from, 0, () -> {
            panel.setVisibility(View.GONE);
            setPanelHeight(panel, from, from);
        });
    }
    void toggleEmojiPanel(View panel, EditText target) { toggleEmojiPanel(panel, target, 0); }
    void toggleEmojiPanel(View panel, EditText target, int startH) {
        if (panel == null) return;
        if (panelSwapping && panelSwapPanel == panel) {
            // 换位途中连点：原地反向，仍由 imeHiddenPx 驱动，不闪不跳
            if (panelSwapToEmoji) swapPanelToKeyboard(panel, target);
            else swapPanelToEmoji(panel, target, startH);
        } else if (panel.getVisibility() == View.VISIBLE) {
            swapPanelToKeyboard(panel, target);
        } else {
            swapPanelToEmoji(panel, target, startH);
        }
    }
    // v94 评论键盘 morph 同步：底部容器高度 = 底栏高 + 高度差 * 键盘进度。
    // 容器底边由 root padding 恒贴键盘顶，展开区顶对齐、超出容器部分裁切；
    // 打开工具栏逐帧露出，关闭逐帧裁掉，落完同帧换底栏。零 translation、
    // 零溢出绘制、只有一个物体在动，不再与键盘/底栏重影叠加。
    void syncComposerOpening() {
        if (!composerOpening || composerMorphWrap == null) return;
        if (composerOpenView == null || composerOpenView.getVisibility() != View.VISIBLE) {
            resetComposerMorphLayout();
            return;
        }
        // 兜底高度动画与 IME 同步不能同时驱动容器高度
        if (composerMorphAnim != null && imeHiddenPx > dp(40)) {
            composerMorphAnim.cancel(); composerMorphAnim = null;
        }
        float f = composerOpenTarget > 0
            ? Math.max(0f, Math.min(1f, (float) imeHiddenPx / composerOpenTarget)) : 1f;
        int h = composerMorphBaseH + Math.round(composerOpenShift * f);
        ViewGroup.LayoutParams wp = composerMorphWrap.getLayoutParams();
        if (wp != null && wp.height != h) {
            wp.height = h;
            composerMorphWrap.setLayoutParams(wp);
        }
        if (composerClosingSync) {
            // 键盘落完同帧收尾换底栏，不等 onEnd、不残留输入框
            if (imeHiddenPx <= dp(2)) finishComposerClosingMorph();
        } else if (f >= 1f) {
            resetComposerMorphLayout(); // 打开到位定格全高，表情面板等照常布局
        }
    }
    void resetComposerMorphLayout() {
        if (composerMorphAnim != null) { composerMorphAnim.cancel(); composerMorphAnim = null; }
        if (composerMorphWrap != null) {
            ViewGroup.LayoutParams wp = composerMorphWrap.getLayoutParams();
            if (wp != null && wp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                wp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                composerMorphWrap.setLayoutParams(wp);
            }
        }
        if (composerMorphInner != null
                && composerMorphInner.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams ip = (FrameLayout.LayoutParams) composerMorphInner.getLayoutParams();
            ip.height = ViewGroup.LayoutParams.WRAP_CONTENT; ip.gravity = Gravity.BOTTOM;
            composerMorphInner.setLayoutParams(ip);
        }
        if (composerOpenView != null) composerOpenView.setTranslationY(0);
        composerOpening = false; composerClosingSync = false;
        composerOpenView = null; composerMorphWrap = null;
        composerMorphInner = null; composerMorphBottom = null;
        composerMorphFinishClose = null;
    }
    void finishComposerClosingMorph() {
        Runnable finish = composerMorphFinishClose;
        resetComposerMorphLayout();
        if (finish != null) finish.run();
    }

    // 展开抖音式评论输入区（入口在评论头/底部栏/回复按钮共用）
    void openComposerOf(EditText say) {
        if (say != null && say.getTag() instanceof Runnable) ((Runnable) say.getTag()).run();
        else focusSay(say);
    }

    void recordEmoji(String em) {
        String rec = prefs.getString("recentEmoji", "");
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        set.add(em);
        if (!rec.isEmpty()) for (String e : rec.split("\\s+")) set.add(e);
        StringBuilder sb = new StringBuilder(); int n = 0;
        for (String e : set) { if (n++ >= 21) break; if (sb.length() > 0) sb.append(' '); sb.append(e); }
        prefs.edit().putString("recentEmoji", sb.toString()).apply();
    }

    java.util.List<String> recentEmojis(int max) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        String rec = prefs.getString("recentEmoji", "");
        if (!rec.isEmpty()) for (String e : rec.split("\\s+")) set.add(e);
        for (String e : EMOJI_CATS[0][1].trim().split("\\s+")) set.add(e);
        java.util.List<String> out = new ArrayList<>(set);
        return out.size() > max ? out.subList(0, max) : out;
    }

    TextView emojiCell(String em, EditText target, int sp) {
        TextView cell = tv(em, sp, INK, false);
        cell.setGravity(Gravity.CENTER); cell.setPadding(dp(2), dp(6), dp(2), dp(6));
        cell.setOnClickListener(v -> { insertAtCursor(target, em); recordEmoji(em); bounce(cell); });
        return cell;
    }

    // 键盘状态常用表情快捷条（抖音式一行横滑）
    View makeQuickEmojiStrip(EditText target) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setBackgroundColor(CARD);
        LinearLayout holder = row(); holder.setPadding(dp(10), 0, dp(10), dp(2));
        hsv.addView(holder);
        Runnable refresh = () -> {
            holder.removeAllViews();
            for (String em : recentEmojis(14)) {
                TextView cell = emojiCell(em, target, 23);
                cell.setPadding(dp(2), dp(1), dp(2), dp(1));
                cell.setLayoutParams(lp(dp(44), -2));
                holder.addView(cell);
            }
        };
        refresh.run();
        hsv.setTag(refresh);
        return hsv;
    }

    // @选人：底部弹层选好友/同学，选完插入 @名字 并把光标放在名字后
    void showMentionPicker(EditText target) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20));
        sheet.setClipToOutline(true);
        sheet.setPadding(dp(16), dp(10), dp(16), dp(26));
        View grab = new View(this);
        grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(10));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        TextView title = tv("选择要 @ 的人", 16, INK, true);
        title.setPadding(0, 0, 0, dp(8)); sheet.addView(title);
        LinearLayout list = col();
        java.util.List<String> names = db.mentionCandidates(me());
        if (names.isEmpty()) {
            TextView e = tv("还没有可以 @ 的人", 14, SUB, false);
            e.setGravity(Gravity.CENTER); e.setPadding(0, dp(22), 0, dp(22)); list.addView(e);
        }
        final Runnable[] closer = new Runnable[1];
        for (int ni = 0; ni < names.size(); ni++) {
            String name = names.get(ni);
            if (ni > 0) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F3F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(52), 0, 0, 0); div.setLayoutParams(divP); list.addView(div);
            }
            LinearLayout line = row(); line.setMinimumHeight(dp(52)); line.setPadding(0, dp(8), 0, dp(8));
            line.addView(avatar(name, 42));
            TextView nameTv = tv(name, 16, INK, false);
            nameTv.setSingleLine(true); nameTv.setEllipsize(TextUtils.TruncateAt.END);
            nameTv.setPadding(dp(12), 0, 0, 0);
            LinearLayout.LayoutParams ccp = lp(0, -2); ccp.weight = 1; nameTv.setLayoutParams(ccp);
            line.addView(nameTv);
            pressBg(line);
            line.setOnClickListener(v -> {
                if (closer[0] != null) closer[0].run();
                insertAtCursor(target, "@" + name + " ");
                new android.os.Handler().postDelayed(() -> focusSay(target), 200);
            });
            list.addView(line);
        }
        ScrollView sv = new ScrollView(this); sv.addView(list);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        sv.setScrollbarFadingEnabled(false);
        int listH = names.isEmpty() ? dp(80) : names.size() * dp(63);
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.62f);
        sv.setLayoutParams(lp(-1, Math.min(listH, maxH)));
        sheet.addView(sv);
        FrameLayout.LayoutParams sheetP = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        dim.addView(sheet, sheetP);
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }

    interface StringCallback { void onPick(String s); }

    // 发送定位：选地点标签附到评论（常用地点 + 自定义），显示在评论时间旁
    void showLocationPicker(StringCallback cb) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20));
        sheet.setClipToOutline(true);
        sheet.setPadding(dp(16), dp(10), dp(16), dp(26));
        View grab = new View(this);
        grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(10));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        TextView title = tv("添加地点", 16, INK, true);
        title.setPadding(0, 0, 0, dp(6)); sheet.addView(title);
        final Runnable[] closer = new Runnable[1];
        String[] places = {"示例省·示例市", "示例大学", "示例城区", "图书馆", "食堂", "宿舍楼下", "操场"};
        for (String place : places) {
            LinearLayout line = row(); line.setPadding(0, dp(10), 0, dp(10));
            IconView pin = new IconView(this, "pin", SUB); pin.setLayoutParams(lp(dp(20), dp(20))); line.addView(pin);
            TextView lab = tv(place, 15, INK, false); lab.setPadding(dp(10), 0, 0, 0); line.addView(lab);
            line.setOnClickListener(v -> {
                if (closer[0] != null) closer[0].run();
                new android.os.Handler().postDelayed(() -> cb.onPick(place), 200);
            });
            sheet.addView(line);
        }
        LinearLayout custom = row(); custom.setPadding(0, dp(10), 0, 0);
        EditText customIn = input("自己写地点", false);
        LinearLayout.LayoutParams cip = lp(0, -2); cip.weight = 1; customIn.setLayoutParams(cip);
        custom.addView(customIn);
        TextView ok = sendCapsule(); ok.setText("确定");
        LinearLayout.LayoutParams okP = lp(dp(64), dp(38)); okP.setMargins(dp(10), 0, 0, 0); ok.setLayoutParams(okP);
        ok.setOnClickListener(v -> {
            String s = customIn.getText().toString().trim();
            if (s.isEmpty()) { toast("先写地点"); return; }
            if (closer[0] != null) closer[0].run();
            new android.os.Handler().postDelayed(() -> cb.onPick(s), 200);
        });
        custom.addView(ok);
        sheet.addView(custom);
        FrameLayout.LayoutParams sheetP = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        dim.addView(sheet, sheetP);
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }

    View makeEmojiPanel(EditText target) { return makeEmojiPanel(target, null); }

    // 表情板块（抖音式）：最上面「最常使用」，下面「全部表情」网格，右下删除+发送胶囊
    View makeEmojiPanel(EditText target, Runnable sendAction) {
        return makeEmojiPanel(target, sendAction, "最常使用", "全部表情");
    }
    View makeEmojiPanel(EditText target, Runnable sendAction, String recentLabel, String allLabel) {
        FrameLayout panel = new FrameLayout(this);
        panel.setBackgroundColor(CARD);
        panel.setVisibility(View.GONE);
        panel.setClipChildren(true); // 等高换位时内容按面板当前高度裁切，不溢出重影
        panel.setLayoutParams(lp(-1, -2)); // v93 面板满宽，不靠内容撑宽
        ScrollView gridScroll = new ScrollView(this);
        gridScroll.setVerticalScrollBarEnabled(false); gridScroll.setHorizontalScrollBarEnabled(false);
        gridScroll.setLayoutParams(new FrameLayout.LayoutParams(-1, dp(300)));
        LinearLayout holder = col(); holder.setPadding(dp(14), dp(8), dp(14), dp(64));
        gridScroll.addView(holder);
        panel.addView(gridScroll);
        TextView recentLab = tv(recentLabel, 13, SUB, false);
        recentLab.setPadding(0, dp(2), 0, dp(2)); holder.addView(recentLab);
        LinearLayout recentRow = row(); holder.addView(recentRow);
        TextView allLab = tv(allLabel, 13, SUB, false);
        allLab.setPadding(0, dp(10), 0, dp(2)); holder.addView(allLab);
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
        for (String[] cat : EMOJI_CATS) for (String e : cat[1].trim().split("\\s+")) all.add(e);
        java.util.List<String> items = new ArrayList<>(all);
        int cols = 7;
        for (int r = 0; r * cols < items.size(); r++) {
            LinearLayout line = row();
            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                TextView cell = idx < items.size() ? emojiCell(items.get(idx), target, 27) : tv("", 27, INK, false);
                LinearLayout.LayoutParams cp = lp(0, -2); cp.weight = 1; cell.setLayoutParams(cp);
                line.addView(cell);
            }
            holder.addView(line);
        }
        Runnable refreshRecent = () -> {
            recentRow.removeAllViews();
            for (String em : recentEmojis(7)) {
                TextView cell = emojiCell(em, target, 27);
                LinearLayout.LayoutParams cp = lp(0, -2); cp.weight = 1; cell.setLayoutParams(cp);
                recentRow.addView(cell);
            }
        };
        refreshRecent.run();
        panel.setTag(refreshRecent);
        // 右下删除 + 发送胶囊（抖音式）
        LinearLayout actions = row();
        TextView del = tv("⌫", 18, 0xFF2B2B2B, false);
        del.setGravity(Gravity.CENTER); del.setPadding(dp(18), dp(6), dp(18), dp(6));
        del.setBackground(roundStroke(CARD, 0xFFE3E3E3, 18));
        del.setElevation(0); // v80 测试补充：表情面板右下删除叉去掉阴影
        del.setOnClickListener(v -> deleteBeforeCursor(target));
        actions.addView(del);
        if (sendAction != null) {
            TextView send = sendCapsule();
            send.setPadding(dp(22), dp(8), dp(22), dp(8));
            send.setElevation(dp(3));
            LinearLayout.LayoutParams sp = lp(-2, -2); sp.setMargins(dp(10), 0, 0, 0); send.setLayoutParams(sp);
            send.setOnClickListener(v -> sendAction.run());
            actions.addView(send);
        }
        FrameLayout.LayoutParams actP = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        actP.setMargins(0, 0, dp(12), dp(10));
        panel.addView(actions, actP);
        emojiPanelScrolls.put(panel, gridScroll);
        emojiPanelActions.put(panel, actions);
        return panel;
    }

    // 发布选图/视频：从相册选，复制到 App 私有目录本地保存，路径存进帖子 media 字段
    static final int REQ_MEDIA = 4101;
    static final int REQ_CHAT_MEDIA = 4102;
    static final int REQ_AVATAR = 4103;
    static final int REQ_COMMENT_MEDIA = 4104;
    static final int REQ_CHAT_CAMERA = 4105;
    static final int REQ_CHAT_FILE = 4106;
    void pickCommentMedia() {
        suppressComposerKeyboardClose = true;
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.setType("*/*");
        it.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        it.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(it, REQ_COMMENT_MEDIA); } catch (Exception e) { toast("打不开相册"); }
    }
    void pickMedia() {
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.setType("*/*");
        it.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        it.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(it, REQ_MEDIA); } catch (Exception e) { toast("打不开相册"); }
    }
    void pickAvatar() {
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.setType("image/*");
        it.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(it, REQ_AVATAR); } catch (Exception e) { toast("打不开相册"); }
    }
    void pickChatMedia(String peer) {
        pendingChatPeer = peer;
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.setType("*/*");
        it.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        it.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(it, REQ_CHAT_MEDIA); } catch (Exception e) { toast("打不开相册"); }
    }
    void pickChatCamera(String peer) {
        pendingChatPeer = peer;
        Intent it = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
        try { startActivityForResult(it, REQ_CHAT_CAMERA); } catch (Exception e) { toast("打不开相机"); }
    }
    void pickChatFile(String peer) {
        pendingChatPeer = peer;
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.setType("*/*");
        it.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(it, REQ_CHAT_FILE); } catch (Exception e) { toast("打不开文件选择"); }
    }
    String displayNameOf(android.net.Uri u) {
        String name = "文件";
        try {
            Cursor c = getContentResolver().query(u, null, null, null, null);
            if (c != null) {
                int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (idx >= 0 && c.moveToFirst()) { String n = c.getString(idx); if (n != null && !n.isEmpty()) name = n; }
                c.close();
            }
        } catch (Exception ignored) {}
        return name;
    }
    String copyFileLocal(android.net.Uri u, String displayName) {
        try {
            String ext = "";
            int dot = displayName.lastIndexOf('.');
            if (dot > 0 && dot < displayName.length() - 1) ext = displayName.substring(dot).replaceAll("[^A-Za-z0-9.]", "");
            if (ext.length() > 10) ext = "";
            java.io.File dir = new java.io.File(getFilesDir(), "files"); dir.mkdirs();
            java.io.File f = new java.io.File(dir, "file_" + System.currentTimeMillis() + "_" + (int)(Math.random()*100000) + ext);
            java.io.InputStream in = getContentResolver().openInputStream(u);
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close(); out.close();
            return f.getAbsolutePath();
        } catch (Exception e) { toast("这个文件没存上"); return null; }
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_COMMENT_MEDIA)
            new android.os.Handler().postDelayed(() -> suppressComposerKeyboardClose = false, 1500);
        if (req == REQ_AVATAR) {
            if (res == RESULT_OK && data != null && data.getData() != null && pendingAvatarPath != null) {
                String saved = copyAvatarLocal(data.getData());
                if (saved != null) {
                    pendingAvatarPath[0] = saved;
                    if (pendingAvatarRefresh != null) pendingAvatarRefresh.run();
                } else toast("这张图读不了，换一张试试");
            }
            pendingAvatarPath = null; pendingAvatarRefresh = null;
            return;
        }
        if (req == REQ_CHAT_CAMERA) {
            String peer = pendingChatPeer; pendingChatPeer = null;
            if (res == RESULT_OK && peer != null && canSendChat(peer, true)) {
                Bitmap bm = null;
                if (data != null && data.getExtras() != null) {
                    Object thumb = data.getExtras().get("data");
                    if (thumb instanceof Bitmap) bm = (Bitmap) thumb;
                }
                if (bm != null) {
                    try {
                        java.io.File dir = new java.io.File(getFilesDir(), "media"); dir.mkdirs();
                        java.io.File f = new java.io.File(dir, "img_" + System.currentTimeMillis() + ".jpg");
                        java.io.FileOutputStream out = new java.io.FileOutputStream(f);
                        bm.compress(Bitmap.CompressFormat.JPEG, 92, out); out.close();
                        db.addMessage(me(), peer, "[照片]", true, "image", f.getAbsolutePath(), 0);
                        pendingChatAnimPeer = peer; popOverlay(); showChat(peer);
                    } catch (Exception e) { toast("照片没存上"); }
                } else toast("没拍到照片");
            }
            return;
        }
        if (req == REQ_CHAT_FILE) {
            String peer = pendingChatPeer; pendingChatPeer = null;
            if (res == RESULT_OK && data != null && data.getData() != null && peer != null && canSendChat(peer, true)) {
                String name = displayNameOf(data.getData());
                String saved = copyFileLocal(data.getData(), name);
                if (saved != null) {
                    db.addMessage(me(), peer, name, true, "file", saved, 0);
                    pendingChatAnimPeer = peer; popOverlay(); showChat(peer);
                }
            }
            return;
        }
        if ((req != REQ_MEDIA && req != REQ_CHAT_MEDIA && req != REQ_COMMENT_MEDIA) || res != RESULT_OK || data == null) return;
        java.util.List<android.net.Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        if (req == REQ_CHAT_MEDIA) {
            String peer = pendingChatPeer; pendingChatPeer = null;
            if (peer == null || !canSendChat(peer, true)) return;
            int sent = 0;
            for (android.net.Uri u : uris) {
                String type = getContentResolver().getType(u);
                boolean video = type != null && type.startsWith("video");
                String saved = copyMediaLocal(u);
                if (saved != null) { db.addMessage(me(), peer, video ? "[视频]" : "[照片]", true, video ? "video" : "image", saved, 0); sent++; }
            }
            if (sent > 0) { pendingChatAnimPeer = peer; popOverlay(); showChat(peer); }
            return;
        }
        if (req == REQ_COMMENT_MEDIA) {
            for (android.net.Uri u : uris) {
                if (pendingCommentMedia.size() >= 9) { toast("最多 9 个"); break; }
                String saved = copyMediaLocal(u);
                if (saved != null) pendingCommentMedia.add(saved);
            }
            if (pendingCommentMediaRefresh != null) pendingCommentMediaRefresh.run();
            return;
        }
        for (android.net.Uri u : uris) {
            if (publishMedia.size() >= 9) { toast("最多 9 个"); break; }
            String saved = copyMediaLocal(u);
            if (saved != null) publishMedia.add(saved);
        }
        if (publishMediaRefresh != null) publishMediaRefresh.run();
    }
    String copyMediaLocal(android.net.Uri u) {
        try {
            String type = getContentResolver().getType(u);
            boolean video = type != null && type.startsWith("video");
            String ext = video ? ".mp4" : ".jpg";
            java.io.File dir = new java.io.File(getFilesDir(), "media"); dir.mkdirs();
            java.io.File f = new java.io.File(dir, (video ? "vid_" : "img_") + System.currentTimeMillis() + "_" + (int)(Math.random()*100000) + ext);
            java.io.InputStream in = getContentResolver().openInputStream(u);
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close(); out.close();
            return f.getAbsolutePath();
        } catch (Exception e) { toast("这张没存上"); return null; }
    }
    // v101 头像专用保存：解码校验+EXIF 转正+居中裁方+缩到最多1024再存 JPEG。
    // 旧版直接原样拷贝并一律改名 .jpg，PNG/HEIC 等格式或横拍照片存下来可能解不出/方向错，
    // 界面就一直不变；现在存之前就确认能显示，读不了明确提示换一张。
    String copyAvatarLocal(android.net.Uri u) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            java.io.InputStream in1 = getContentResolver().openInputStream(u);
            BitmapFactory.decodeStream(in1, null, o); in1.close();
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 1024 && o.outHeight / (sample * 2) >= 1024) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            java.io.InputStream in2 = getContentResolver().openInputStream(u);
            Bitmap bm = BitmapFactory.decodeStream(in2, null, o2); in2.close();
            if (bm == null) return null;
            try {
                java.io.InputStream in3 = getContentResolver().openInputStream(u);
                android.media.ExifInterface ex = new android.media.ExifInterface(in3); in3.close();
                int ori = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL);
                android.graphics.Matrix m = new android.graphics.Matrix();
                if (ori == android.media.ExifInterface.ORIENTATION_ROTATE_90) m.postRotate(90);
                else if (ori == android.media.ExifInterface.ORIENTATION_ROTATE_180) m.postRotate(180);
                else if (ori == android.media.ExifInterface.ORIENTATION_ROTATE_270) m.postRotate(270);
                else if (ori == android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL) m.postScale(-1, 1);
                else if (ori == android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL) m.postScale(1, -1);
                if (!m.isIdentity()) bm = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
            } catch (Exception ignored) {}
            int side = Math.min(bm.getWidth(), bm.getHeight());
            Bitmap sq = Bitmap.createBitmap(bm, (bm.getWidth() - side) / 2, (bm.getHeight() - side) / 2, side, side);
            if (side > 1024) sq = Bitmap.createScaledBitmap(sq, 1024, 1024, true);
            java.io.File dir = new java.io.File(getFilesDir(), "media"); dir.mkdirs();
            java.io.File f = new java.io.File(dir, "avatar_" + System.currentTimeMillis() + "_" + (int)(Math.random()*100000) + ".jpg");
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            sq.compress(Bitmap.CompressFormat.JPEG, 92, out); out.close();
            return f.getAbsolutePath();
        } catch (Exception e) { return null; }
    }
    boolean isVideoPath(String path) { return path.contains("/vid_") || path.toLowerCase().endsWith(".mp4"); }
    ImageView mediaThumb(String path, int sizeDp) {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setLayoutParams(lp(dp(sizeDp), dp(sizeDp)));
        Bitmap bm = isVideoPath(path) ? videoFrame(path) : cachedBitmap(path, dp(Math.max(sizeDp, 80)));
        if (bm != null) iv.setImageBitmap(bm); else iv.setBackground(round(0xFFDCE8DC, 10));
        return iv;
    }

    void focusSay(EditText say) {
        if (say == null) return;
        // 等展开区完成布局的下一帧再聚焦弹键盘：刚 VISIBLE 还没量好就 showSoftInput，
        // 键盘会升起又因焦点框位置变化落下再升起（反复闪）；收起后排队的请求靠 isShown 丢弃。
        say.post(() -> {
            if (!say.isShown()) return;
            // v91：表情面板正打开且不是正在等高换回键盘时，排队的弹键盘
            // 请求直接丢弃，防键盘升到面板下面叠高（点输入框同理不升）
            if (activeEmojiPanel != null && activeEmojiPanel.getVisibility() == View.VISIBLE
                    && panelInputTargets.get(activeEmojiPanel) == say
                    && !(panelSwapping && panelSwapPanel == activeEmojiPanel && !panelSwapToEmoji)) return;
            // v91：显式弹键盘的路径恢复点按升键盘（表情打开期间被关掉过，
            // 收起展开区/切语音等直接 GONE 面板的路径靠这里兜底恢复）
            say.setShowSoftInputOnFocus(true);
            say.requestFocus();
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(say, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        });
    }

    String timeText(long ts) {
        long diff = System.currentTimeMillis() - ts;
        if (diff < 60000) return "刚刚";
        if (diff < 3600000) return (diff / 60000) + "分钟前";
        if (diff < 86400000) return (diff / 3600000) + "小时前";
        if (diff < 30L * 86400000L) return (diff / 86400000) + "天前";
        return new java.text.SimpleDateFormat("MM-dd", Locale.CHINA).format(new Date(ts));
    }

    // 小红书评论时间：今天时分 / 昨天 时分 / 月-日 时分 / 跨年年月日
    String xhsTimeText(long ts) {
        long diff = System.currentTimeMillis() - ts;
        if (diff < 60000) return "刚刚";
        if (diff < 3600000) return (diff / 60000) + "分钟前";
        java.util.Calendar now = java.util.Calendar.getInstance();
        java.util.Calendar cal = java.util.Calendar.getInstance(); cal.setTimeInMillis(ts);
        String hm = new java.text.SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(ts));
        boolean sameDay = now.get(java.util.Calendar.YEAR) == cal.get(java.util.Calendar.YEAR)
            && now.get(java.util.Calendar.DAY_OF_YEAR) == cal.get(java.util.Calendar.DAY_OF_YEAR);
        if (sameDay) return hm;
        java.util.Calendar yest = java.util.Calendar.getInstance(); yest.add(java.util.Calendar.DAY_OF_YEAR, -1);
        if (yest.get(java.util.Calendar.YEAR) == cal.get(java.util.Calendar.YEAR)
                && yest.get(java.util.Calendar.DAY_OF_YEAR) == cal.get(java.util.Calendar.DAY_OF_YEAR)) return "昨天 " + hm;
        if (now.get(java.util.Calendar.YEAR) == cal.get(java.util.Calendar.YEAR))
            return new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(ts));
        return new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(ts));
    }

    View commentRow(Comment c, boolean isReply, String parentAuthor, Post post, EditText[] sayRef, long[] replyTo, String[] replyName, Runnable onChanged) {
        String postAuthor = post.author;
        // 小红书式评论行：左头像，右灰昵称（作者带浅红胶囊）/正文/时间 地点 回复，点赞踩与时间行同线
        LinearLayout line = row(); line.setGravity(Gravity.TOP);
        line.setPadding(dp(isReply ? 50 : 0), dp(6), 0, dp(6));
        View av = avatar(c.author, isReply ? 32 : 40);
        av.setOnClickListener(v -> showProfile(c.author));
        line.addView(av);
        LinearLayout cc = col(); cc.setPadding(dp(10), dp(1), 0, 0);
        LinearLayout nameRow = row();
        TextView nameTv = tv(c.author, 14, SUB, false);
        nameTv.setOnClickListener(v -> showProfile(c.author));
        nameRow.addView(nameTv);
        if (c.pinned) {
            TextView badge = tv("置顶", 11, GREEN, true);
            badge.setBackground(round(0xFFE3F2E6, 10));
            badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            LinearLayout.LayoutParams bp = lp(-2, -2); bp.setMargins(dp(6), 0, 0, 0); badge.setLayoutParams(bp);
            nameRow.addView(badge);
        }
        if (c.author.equals(postAuthor)) {
            TextView badge = tv("作者", 11, RED, false);
            badge.setBackground(round(0xFFFDECEC, 10));
            badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            LinearLayout.LayoutParams bp = lp(-2, -2); bp.setMargins(dp(6), 0, 0, 0); badge.setLayoutParams(bp);
            nameRow.addView(badge);
        }
        if (c.priv) {
            TextView badge = tv("仅发帖人可见", 11, SUB, false);
            badge.setBackground(round(0xFFF0F3F0, 10));
            badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            LinearLayout.LayoutParams bp = lp(-2, -2); bp.setMargins(dp(6), 0, 0, 0); badge.setLayoutParams(bp);
            nameRow.addView(badge);
        }
        cc.addView(nameRow);
        // v107 小红书式回复：回给楼中某人的显示「回复 某某：内容」
        // （回复两个字加粗深色、名字灰色、冒号后接正文）；直接回楼主的不加前缀。
        String replyPrefix = "";
        if (isReply && c.replyTo != null && !c.replyTo.isEmpty() && !c.replyTo.equals(parentAuthor)) replyPrefix = c.replyTo;
        if ((c.body != null && !c.body.isEmpty()) || !replyPrefix.isEmpty()) {
            String bodyText = c.body == null ? "" : c.body;
            String full = replyPrefix.isEmpty() ? bodyText : "回复 " + replyPrefix + "：" + bodyText;
            TextView bodyTv = tv("", 16, INK, false);
            android.text.SpannableString span = new android.text.SpannableString(full);
            if (!replyPrefix.isEmpty()) {
                span.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, 2,
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                span.setSpan(new android.text.style.ForegroundColorSpan(SUB), 3, 3 + replyPrefix.length(),
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("@[^\\s@]+").matcher(full);
            while (m.find()) {
                span.setSpan(new android.text.style.ForegroundColorSpan(0xFF2F4B7C), m.start(), m.end(),
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            bodyTv.setText(span);
            bodyTv.setLineSpacing(dp(3), 1f); bodyTv.setPadding(0, dp(3), 0, dp(4));
            cc.addView(bodyTv);
        }
        // 评论带的照片/视频/语音
        if (c.media != null && !c.media.isEmpty()) {
            if (c.dur > 0) {
                // v77 评论语音跟私信一样微信式，但颜色不要绿色：自己和别人都白色，
                // 6dp 小圆角+朝左头像的小尾巴、无描边无投影、按下整泡变深不缩放；
                // 声波无圈三道弧在左、秒数在右，宽度随秒数变长（约84dp起、封顶216dp），
                // 点击播放三道弧逐道出现循环（wxvoiceL 走微信动画，同帧出第一道）。
                LinearLayout vb = row();
                vb.setPadding(dp(18), dp(9), dp(12), dp(9));
                vb.setBackground(wxVoiceBubbleBg(false, true));
                vb.setElevation(0);
                IconView wave = new IconView(this, "wxvoiceL", 0xFF262626);
                wave.setLayoutParams(lp(dp(20), dp(20))); vb.addView(wave);
                TextView durTv = tv(Math.max(1, c.dur) + "\"", 15, 0xFF262626, false);
                durTv.setPadding(dp(7), 0, 0, 0); vb.addView(durTv);
                int voiceW = Math.min(216, 80 + Math.max(1, c.dur) * 4);
                LinearLayout.LayoutParams vbP = lp(dp(voiceW), dp(40));
                vbP.setMargins(0, dp(9), 0, dp(5)); vb.setLayoutParams(vbP); // 与留言人名字拉开间距，不贴名字
                final String voicePath = c.media;
                bindVoiceBubble(vb, voicePath, wave);
                // 气泡任意区域都能点播；按下整泡变深（微信式 pressed），不缩放，
                // 触摸不消费，评论长按菜单/滚动照常。
                setClickRecursive(vb, v -> playVoice(voicePath, wave, vb));
                setTouchRecursive(vb, (v, e) -> {
                    int a = e.getActionMasked();
                    if (a == MotionEvent.ACTION_DOWN) vb.setPressed(true);
                    else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) vb.setPressed(false);
                    return false;
                });
                cc.addView(vb);
            } else {
                for (String path : c.media.split("\n")) {
                    if (path.trim().isEmpty()) continue;
                    if (isVideoPath(path)) {
                        int[] vs = videoSize(path);
                        int vw = dp(210);
                        int vh = Math.max(dp(120), Math.min(dp(300), (int) ((long) vw * vs[1] / Math.max(1, vs[0]))));
                        FrameLayout cov = videoCover(path, 12);
                        LinearLayout.LayoutParams vtP = lp(vw, vh); vtP.setMargins(0, dp(4), 0, dp(4)); cov.setLayoutParams(vtP);
                        cov.setOnClickListener(v -> playVideoInline(cov, path));
                        cc.addView(cov);
                    } else {
                        ImageView iv = new ImageView(this);
                        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        try { Bitmap bm = BitmapFactory.decodeFile(path); if (bm != null) iv.setImageBitmap(bm); } catch (Exception ignored) {}
                        iv.setOutlineProvider(new ViewOutlineProvider() {
                            public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12)); }
                        });
                        iv.setClipToOutline(true);
                        LinearLayout.LayoutParams ivP = lp(dp(150), dp(150)); ivP.setMargins(0, dp(4), 0, dp(4)); iv.setLayoutParams(ivP);
                        iv.setOnClickListener(v -> {
                            LinearLayout full = col(); full.setBackgroundColor(0xFF000000); full.setGravity(Gravity.CENTER);
                            ImageView big = new ImageView(this);
                            big.setScaleType(ImageView.ScaleType.FIT_CENTER);
                            try { Bitmap bm = BitmapFactory.decodeFile(path); if (bm != null) big.setImageBitmap(bm); } catch (Exception ignored) {}
                            big.setLayoutParams(lp(-1, -1));
                            full.addView(big);
                            full.setOnClickListener(x -> popOverlay());
                            pushOverlay(full);
                        });
                        cc.addView(iv);
                    }
                }
            }
        }
        // 时间 地点 回复 + 右侧爱心/踩脸同水平线
        LinearLayout meta = row();
        String metaText = xhsTimeText(c.ts) + (c.location == null || c.location.isEmpty() ? "" : " " + c.location);
        meta.addView(tv(metaText, 13, SUB, false));
        TextView replyBtn = tv("回复", 13, 0xFF333333, true); replyBtn.setPadding(dp(14), dp(2), dp(8), dp(2));
        replyBtn.setOnClickListener(v -> {
            replyTo[0] = isReply ? c.parent : c.id; replyName[0] = c.author;
            if (sayRef[0] != null) { sayRef[0].setHint("回复 " + c.author + "："); openComposerOf(sayRef[0]); }
        });
        meta.addView(replyBtn);
        View spacer = new View(this);
        LinearLayout.LayoutParams sp = lp(0, 1); sp.weight = 1; spacer.setLayoutParams(sp);
        meta.addView(spacer);
        final boolean[] liked = {c.liked}, disliked = {c.disliked};
        final int[] likeN = {c.likes}, dislikeN = {c.dislikes};
        IconView likeIcon = new IconView(this, "heart", liked[0] ? RED : SUB);
        likeIcon.setState(liked[0] ? RED : SUB, liked[0]); likeIcon.setLayoutParams(lp(dp(20), dp(20)));
        TextView likeNum = tv(likeN[0] > 0 ? "" + likeN[0] : "", 13, liked[0] ? RED : SUB, false); likeNum.setPadding(dp(4), 0, 0, 0);
        IconView dislikeIcon = new IconView(this, "sadface", disliked[0] ? INK : SUB);
        dislikeIcon.setState(disliked[0] ? INK : SUB, disliked[0]); dislikeIcon.setLayoutParams(lp(dp(22), dp(22)));
        TextView dislikeNum = tv(dislikeN[0] > 0 ? "" + dislikeN[0] : "", 13, disliked[0] ? INK : SUB, false); dislikeNum.setPadding(dp(4), 0, 0, 0);
        Runnable syncVote = () -> {
            likeIcon.setState(liked[0] ? RED : SUB, liked[0]);
            likeNum.setText(likeN[0] > 0 ? "" + likeN[0] : ""); likeNum.setTextColor(liked[0] ? RED : SUB);
            dislikeIcon.setState(disliked[0] ? INK : SUB, disliked[0]);
            dislikeNum.setText(dislikeN[0] > 0 ? "" + dislikeN[0] : ""); dislikeNum.setTextColor(disliked[0] ? INK : SUB);
        };
        LinearLayout likeBox = row();
        likeBox.addView(likeIcon); likeBox.addView(likeNum); likeBox.setPadding(dp(6), dp(4), dp(2), dp(4));
        likeBox.setOnClickListener(v -> {
            db.toggleCommentLike(c.id);
            if (liked[0]) { liked[0] = false; likeN[0]--; }
            else { liked[0] = true; likeN[0]++; if (disliked[0]) { disliked[0] = false; dislikeN[0]--; } }
            syncVote.run(); bounce(likeIcon);
        });
        LinearLayout dislikeBox = row();
        dislikeBox.addView(dislikeIcon); dislikeBox.addView(dislikeNum); dislikeBox.setPadding(dp(14), dp(4), dp(0), dp(4));
        dislikeBox.setOnClickListener(v -> {
            db.toggleCommentDislike(c.id);
            if (disliked[0]) { disliked[0] = false; dislikeN[0]--; }
            else { disliked[0] = true; dislikeN[0]++; if (liked[0]) { liked[0] = false; likeN[0]--; } }
            syncVote.run(); bounce(dislikeIcon);
        });
        meta.addView(likeBox); meta.addView(dislikeBox);
        cc.addView(meta);
        LinearLayout.LayoutParams ccp = lp(0, -2); ccp.weight = 1; cc.setLayoutParams(ccp); line.addView(cc);
        // 长按评论（小红书式菜单）：回复/收藏/复制/引用发笔记/私信/删除/不喜欢/举报
        Runnable doReply = () -> {
            replyTo[0] = isReply ? c.parent : c.id; replyName[0] = c.author;
            if (sayRef[0] != null) { sayRef[0].setHint("回复 " + c.author + "："); openComposerOf(sayRef[0]); }
        };
        line.setOnLongClickListener(v -> { vibrate(); showCommentMenu(c, post, doReply, onChanged); return true; });
        cc.setOnLongClickListener(v -> { vibrate(); showCommentMenu(c, post, doReply, onChanged); return true; });
        return line;
    }

    void showProfile(String name) {
        String[] prof = db.profile(name); // gender, age, uid, bio
        LinearLayout page = col(); page.setBackgroundColor(BG);
        final TextView[] fbHolder = new TextView[1];
        final Runnable[] refreshStats = new Runnable[1];
        final Runnable[] refreshName = new Runnable[1];
        View dotsBtn = null;
        if (!name.equals(me())) {
            FrameLayout dotsBox = new FrameLayout(this);
            IconView dots = new IconView(this, "dots", INK);
            dotsBox.addView(dots, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
            dotsBox.setLayoutParams(lp(dp(40), dp(40)));
            dotsBox.setOnClickListener(v -> showProfileMenu(name, fbHolder, refreshStats, refreshName));
            dotsBtn = dotsBox;
        }
        page.addView(topBar("", dotsBtn));
        LinearLayout body = col(); body.setPadding(dp(16), dp(8), dp(16), dp(24));
        LinearLayout head = row(); head.setGravity(Gravity.TOP);
        View profileAvatar = avatar(name, 60);
        profileAvatar.setOnClickListener(v -> {
            if (name.equals(me())) {
                String[] holder = {db.profile(name)[5]};
                showAvatarPreview(name, null, true, holder, () -> {
                    db.saveAvatar(name, holder[0]); toast("头像已更新"); invalidateAllTabs(); pendingScrolls = captureUnderTopScrolls(); popOverlay(); showProfile(name);
                });
            } else showAvatarPreview(name, null, false, null, null);
        });
        head.addView(profileAvatar);
        LinearLayout info = col(); info.setPadding(dp(14), dp(2), 0, 0);
        TextView profileNameTv = nameGenderAge(displayName(name), prof);
        info.addView(profileNameTv);
        TextView nickLine = tv("昵称：" + name, 12, SUB, false);
        nickLine.setPadding(0, dp(2), 0, 0);
        nickLine.setVisibility(displayName(name).equals(name) ? View.GONE : View.VISIBLE);
        info.addView(nickLine);
        // v81 电话颜色与 ID 一样（SUB 灰），后面加与 ID 相同的复制图标，点图标直接复制
        LinearLayout phoneRow = row();
        phoneRow.setPadding(0, dp(3), 0, 0);
        TextView phoneLine = tv("", 13, SUB, false);
        phoneRow.addView(phoneLine);
        phoneRow.addView(copyBox("电话", () -> phoneOf(name), "电话已复制"));
        info.addView(phoneRow);
        // 备注保存后原地更新名字行，主页不弹掉重建（不露底下详情、不丢滚动位置、无重影）
        refreshName[0] = () -> {
            profileNameTv.setText(nameGenderAge(displayName(name), prof).getText());
            fitNameText(profileNameTv);
            nickLine.setVisibility(displayName(name).equals(name) ? View.GONE : View.VISIBLE);
            String ph = phoneOf(name);
            phoneLine.setText(ph.isEmpty() ? "" : "电话：" + ph);
            phoneRow.setVisibility(ph.isEmpty() ? View.GONE : View.VISIBLE);
        };
        refreshName[0].run();
        LinearLayout idLine = idLine(prof[2]); idLine.setPadding(0, dp(1), 0, 0); info.addView(idLine);
        LinearLayout.LayoutParams infop = lp(0, -2); infop.weight = 1; info.setLayoutParams(infop);
        head.addView(info); body.addView(head);
        body.addView(bioBubble(prof[3], 2));
        // 获赞/关注/粉丝（点关注看TA关注的人、点粉丝看TA的粉丝，原地展开）
        LinearLayout stats = row(); stats.setGravity(Gravity.CENTER); stats.setPadding(0, dp(8), 0, dp(2));
        stats.setLayoutParams(lp(-1, -2));
        String[] labels = {"获赞", "关注", "粉丝"};
        final TextView[] statNums = new TextView[3];
        final TextView[] statLabs = new TextView[3];
        final View[] statBars = new View[3];
        final LinearLayout[] statCols = new LinearLayout[3];
        final int[] relOpen = {-1}; // -1 收起，0 关注，1 粉丝
        refreshStats[0] = () -> {
            int[] nn = db.profileStats(name);
            for (int i = 0; i < 3; i++) {
                statNums[i].setText("" + nn[i]);
                boolean sel = (i == 1 && relOpen[0] == 0) || (i == 2 && relOpen[0] == 1);
                statCols[i].setBackground(null);
                statNums[i].setTextColor(sel ? 0xFF1F7A4D : INK);
                statLabs[i].setTextColor(sel ? 0xFF1F7A4D : SUB);
                if (statBars[i] != null) {
                    statBars[i].animate().cancel();
                    statBars[i].animate().alpha(sel ? 1f : 0f).scaleX(sel ? 1f : 0.3f)
                        .setDuration(240)
                        .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
                }
            }
        };
        for (int i = 0; i < 3; i++) {
            LinearLayout st = col(); st.setGravity(Gravity.CENTER_HORIZONTAL);
            st.setPadding(0, dp(6), 0, dp(6));
            statNums[i] = tv("0", 17, INK, true);
            statNums[i].setGravity(Gravity.CENTER); statNums[i].setLayoutParams(lp(-1, -2));
            st.addView(statNums[i]);
            statLabs[i] = tv(labels[i], 12, SUB, false);
            statLabs[i].setGravity(Gravity.CENTER); statLabs[i].setLayoutParams(lp(-1, -2));
            statLabs[i].setPadding(0, dp(2), 0, 0); st.addView(statLabs[i]);
            View bar = new View(this);
            bar.setBackground(round(GREEN, 2));
            LinearLayout.LayoutParams barP = lp(dp(20), dp(3));
            barP.gravity = Gravity.CENTER_HORIZONTAL; barP.setMargins(0, dp(5), 0, 0);
            bar.setLayoutParams(barP); bar.setAlpha(0f); bar.setScaleX(0.3f);
            statBars[i] = bar; st.addView(bar);
            LinearLayout.LayoutParams stp = lp(0, -2); stp.weight = 1; stp.setMargins(dp(2), 0, dp(2), 0);
            st.setLayoutParams(stp);
            statCols[i] = st;
            stats.addView(st);
        }
        body.addView(stats);
        LinearLayout relBox = col();
        relBox.setBackground(roundStroke(CARD, 0xFFE1E8E1, 16));
        relBox.setPadding(dp(14), dp(6), dp(14), dp(6));
        LinearLayout.LayoutParams relBoxP = lp(-1, -2); relBoxP.setMargins(0, dp(10), 0, 0); relBox.setLayoutParams(relBoxP);
        relBox.setVisibility(View.GONE);
        body.addView(relBox);
        final Runnable[] renderRel = new Runnable[1];
        renderRel[0] = () -> {
            relBox.removeAllViews();
            boolean following = relOpen[0] == 0;
            List<String> names = db.relations(name, following);
            if (names.isEmpty()) {
                TextView e = tv(following ? (name.equals(me()) ? "还没有关注的人" : "TA还没有关注的人")
                                           : (name.equals(me()) ? "还没有粉丝" : "TA还没有粉丝"), 14, SUB, false);
                e.setGravity(Gravity.CENTER); e.setPadding(0, dp(16), 0, dp(16));
                relBox.addView(e);
            }
            for (int i = 0; i < names.size(); i++) {
                String n = names.get(i);
                if (i > 0) {
                    View div = new View(this); div.setBackgroundColor(0xFFF0F2F0);
                    div.setLayoutParams(lp(-1, Math.max(1, dp(1) / 2))); relBox.addView(div);
                }
                LinearLayout line = row(); line.setPadding(0, dp(10), 0, dp(10));
                line.addView(avatar(n, 40));
                TextView relName = tv(displayName(n), 15, INK, true);
                relName.setSingleLine(true); relName.setEllipsize(TextUtils.TruncateAt.END);
                relName.setPadding(dp(12), 0, dp(8), 0);
                LinearLayout.LayoutParams relNameP = lp(0, -2); relNameP.weight = 1; relName.setLayoutParams(relNameP);
                line.addView(relName);
                if (n.equals(me())) {
                    TextView meTag = tv("我", 12, SUB, true);
                    meTag.setGravity(Gravity.CENTER); meTag.setBackground(round(0xFFF0F3F0, 14));
                    meTag.setPadding(dp(14), dp(6), dp(14), dp(6));
                    line.addView(meTag);
                } else {
                    final boolean[] folN = {db.isFollowing(me(), n)};
                    boolean followsMeN = db.isFollowing(n, me());
                    TextView pill = tv(folN[0] ? (followsMeN ? "互关" : "已关注") : (followsMeN ? "回关" : "关注"),
                        12, folN[0] ? GREEN : 0xFFFFFFFF, true);
                    pill.setGravity(Gravity.CENTER);
                    pill.setBackground(round(folN[0] ? LIGHT : GREEN, 14));
                    pill.setPadding(dp(14), dp(6), dp(14), dp(6));
                    pill.setOnClickListener(v -> {
                        if (!loggedIn()) { showLogin(); return; }
                        db.toggleFollow(me(), n); folN[0] = !folN[0]; invalidateTabs(1, 4);
                        boolean fm = db.isFollowing(n, me());
                        pill.setText(folN[0] ? (fm ? "互关" : "已关注") : (fm ? "回关" : "关注"));
                        pill.setTextColor(folN[0] ? GREEN : 0xFFFFFFFF);
                        pill.setBackground(round(folN[0] ? LIGHT : GREEN, 14));
                        bounce(pill);
                        if (fbHolder[0] != null && n.equals(name)) {
                            fbHolder[0].setText(folN[0] ? (fm ? "互关" : "已关注") : (fm ? "回关" : "关注"));
                        }
                        if (refreshStats[0] != null) refreshStats[0].run();
                        if (name.equals(me())) renderRel[0].run();
                    });
                    line.addView(pill);
                }
                line.setOnClickListener(v -> showProfile(n));
                line.setAlpha(0f); line.setTranslationY(dp(10));
                final int rowIdx = i;
                line.postDelayed(() -> line.animate().alpha(1f).translationY(0).setDuration(260)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start(),
                    Math.min(rowIdx, 6) * 40L);
                relBox.addView(line);
            }
        };
        View.OnClickListener statClick = v -> {
            int which = v == statCols[1] ? 0 : 1;
            vibrate();
            if (relOpen[0] == which) {
                relOpen[0] = -1; refreshStats[0].run();
                animateExpand(relBox, false);
            } else if (relOpen[0] == -1) {
                relOpen[0] = which; renderRel[0].run(); refreshStats[0].run();
                animateExpand(relBox, true);
            } else {
                relOpen[0] = which; refreshStats[0].run();
                swapExpand(relBox, renderRel[0]);
            }
        };
        statCols[1].setOnClickListener(statClick);
        statCols[2].setOnClickListener(statClick);
        refreshStats[0].run();
        if (!name.equals(me())) {
            LinearLayout ops = row(); ops.setPadding(0, dp(14), 0, dp(2));
            final boolean[] fol = {db.isFollowing(me(), name)};
            boolean followsMe = db.isFollowing(name, me());
            TextView fb = primaryBtn(fol[0] ? (followsMe ? "互关" : "已关注") : (followsMe ? "回关" : "关注"));
            fbHolder[0] = fb;
            fb.setTextSize(14); fb.setPadding(dp(16), dp(9), dp(16), dp(9));
            LinearLayout.LayoutParams fbp = lp(0, -2); fbp.weight = 1; fbp.setMargins(0, 0, dp(10), 0); fb.setLayoutParams(fbp);
            fb.setOnClickListener(v -> {
                if (!loggedIn()) { showLogin(); return; }
                db.toggleFollow(me(), name); fol[0] = !fol[0]; invalidateTabs(1, 4);
                fb.setText(fol[0] ? (followsMe ? "互关" : "已关注") : (followsMe ? "回关" : "关注"));
                if (refreshStats[0] != null) refreshStats[0].run();
            });
            TextView msg = chip("私信", false); msg.setTextSize(14); msg.setPadding(dp(16), dp(9), dp(16), dp(9));
            LinearLayout.LayoutParams msgp = lp(0, -2); msgp.weight = 1; msg.setLayoutParams(msgp);
            msg.setOnClickListener(v -> { if (loggedIn()) showChat(name); else showLogin(); });
            ops.addView(fb); ops.addView(msg); body.addView(ops);
        }
        // 帖子/推荐/收藏 tab
        final int[] ptab = {0};
        LinearLayout tabs = row(); tabs.setGravity(Gravity.CENTER); tabs.setPadding(0, dp(10), 0, dp(10));
        LinearLayout listBox = col();
        String[] tabNames = {"帖子", "推荐", "收藏"};
        List<TextView> tabViews = new ArrayList<>();
        Runnable renderList = () -> {
            listBox.removeAllViews();
            List<Post> posts = db.profilePosts(name, ptab[0], name.equals(me()));
            if (posts.isEmpty()) {
                TextView e = tv("还没有内容", 14, SUB, false); e.setGravity(Gravity.CENTER); e.setPadding(0, dp(30), 0, dp(30));
                listBox.addView(e);
            } else {
                listBox.addView(postWaterfall(posts));
            }
            for (int i = 0; i < tabViews.size(); i++) {
                boolean sel = ptab[0] == i;
                tabViews.get(i).setBackground(round(sel ? LIGHT : BG, 18));
                tabViews.get(i).setTextColor(sel ? GREEN : SUB);
            }
        };
        for (int i = 0; i < tabNames.length; i++) {
            final int idx = i;
            TextView t = tv(tabNames[i], 15, SUB, true); t.setGravity(Gravity.CENTER);
            t.setPadding(dp(18), dp(6), dp(18), dp(6));
            LinearLayout.LayoutParams tp2 = lp(-2, -2); tp2.setMargins(dp(4), 0, dp(4), 0); t.setLayoutParams(tp2);
            t.setOnClickListener(v -> { ptab[0] = idx; renderList.run(); });
            tabViews.add(t); tabs.addView(t);
        }
        body.addView(tabs); body.addView(listBox);
        renderList.run();
        ScrollView sv = scroll(body);
        sv.setLayoutParams(lp(-1, 0)); ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        page.addView(sv);
        pushOverlay(page);
    }

    // 用户主页右上角三点：细致小窗口（无锯齿、自然淡入缩放），拉黑/举报/删除好友（关注后才出现）
    void showProfileMenu(String name, TextView[] fbHolder, Runnable[] refreshStats, Runnable[] refreshName) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x33000000);
        dim.setAlpha(0f);
        LinearLayout card = col();
        card.setBackground(softCard(20));
        softElev(card, 14);
        card.setPadding(0, dp(7), 0, dp(7));
        boolean blocked = prefs.getBoolean(acctKey("blocked_", name), false);
        boolean following = db.isFollowing(me(), name);
        // label, icon, red?
        List<String[]> items = new ArrayList<>();
        items.add(new String[]{"设置备注", "edit", "0"});
        items.add(new String[]{blocked ? "解除拉黑" : "拉黑", "ban", "0"});
        items.add(new String[]{"举报", "warn", "0"});
        if (following) items.add(new String[]{"删除好友", "userx", "1"});
        final Runnable[] closer = new Runnable[1];
        for (int i = 0; i < items.size(); i++) {
            String[] it = items.get(i);
            if (i > 0) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F2F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(16), 0, dp(16), 0); div.setLayoutParams(divP); card.addView(div);
            }
            LinearLayout line = row(); line.setPadding(dp(16), dp(11), dp(18), dp(11));
            FrameLayout iconBox = new FrameLayout(this);
            iconBox.setBackground(round(it[2].equals("1") ? 0xFFFDECEC : 0xFFF0F6F1, 12));
            IconView icon = new IconView(this, it[1], it[2].equals("1") ? RED : 0xFF4A5A4F);
            iconBox.addView(icon, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
            iconBox.setLayoutParams(lp(dp(36), dp(36)));
            line.addView(iconBox);
            TextView lab = tv(it[0], 15, it[2].equals("1") ? RED : INK, false);
            lab.setPadding(dp(12), 0, 0, 0); line.addView(lab);
            line.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) v.setBackgroundColor(0xFFF4F7F4);
                else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) v.setBackgroundColor(0x00000000);
                return false;
            });
            line.setOnClickListener(v -> {
                if (closer[0] != null) closer[0].run();
                new android.os.Handler().postDelayed(() -> {
                    if (it[1].equals("edit")) {
                        // 备注页完成只弹备注页、原地刷新主页名字；旧版再弹主页重建，
                        // 键盘还没收就露底下详情页，看着像直接跳回帖子详情
                        showRemarkPage(name, () -> {
                            if (refreshName != null && refreshName[0] != null) refreshName[0].run();
                        });
                    } else if (it[1].equals("ban")) {
                        showBlacklistDialog(name, null);
                    } else if (it[1].equals("warn")) {
                        showReportSheet(name, reason -> { db.reportUser(name, reason, me()); toast("已举报，管理员会处理"); });
                    } else {
                        showDeleteFriendDialog(name, () -> {
                            if (fbHolder != null && fbHolder[0] != null) fbHolder[0].setText("关注");
                            if (refreshStats != null && refreshStats[0] != null) refreshStats[0].run();
                        });
                    }
                }, 180);
            });
            card.addView(line);
        }
        FrameLayout.LayoutParams cardP = new FrameLayout.LayoutParams(dp(216), -2, Gravity.TOP | Gravity.RIGHT);
        cardP.setMargins(0, dp(56), dp(12), 0);
        dim.addView(card, cardP);
        closer[0] = () -> {
            if (activeSheetClose == closer[0]) activeSheetClose = null;
            dim.animate().alpha(0f).setDuration(160).start();
            card.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).translationY(-dp(6)).setDuration(160)
                .withEndAction(() -> { overlays.remove(dim); root.removeView(dim); updateAuditFab(); }).start();
        };
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        card.setOnClickListener(v -> {});
        pushOverlay(dim);
        card.post(() -> { card.setPivotX(card.getWidth() - dp(24)); card.setPivotY(0); });
        card.setAlpha(0f); card.setScaleX(0.9f); card.setScaleY(0.9f); card.setTranslationY(-dp(10));
        dim.animate().alpha(1f).setDuration(220).start();
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0).setDuration(340)
            .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1.2f, 0.36f, 1f)).start();
    }

    void showLogin() {
        LinearLayout page = col(); page.setBackgroundColor(BG);
        page.addView(topBar("宿舍 Beta", null));
        LinearLayout body = col(); body.setPadding(dp(20), dp(20), dp(20), dp(20));
        body.addView(tv("校园论坛", 26, INK, true));
        body.addView(tv("宿舍四人 Beta · 邀请码注册，昵称+PIN 登录", 14, SUB, false));
        final boolean[] register = {true};
        LinearLayout seg = row(); seg.setPadding(0, dp(18), 0, dp(14));
        TextView rBtn = chip("注册", true), lBtn = chip("登录", false);
        LinearLayout.LayoutParams rbp = lp(-2, -2); rbp.setMargins(0, 0, dp(8), 0); rBtn.setLayoutParams(rbp);
        seg.addView(rBtn); seg.addView(lBtn); body.addView(seg);
        EditText invite = input("宿舍邀请码（第一个注册的人自己设置）", false);
        EditText nick = input("昵称", false);
        EditText pin = input("PIN（4-8位数字）", false); pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        for (EditText e : new EditText[]{invite, nick, pin}) { LinearLayout.LayoutParams p = lp(-1, -2); p.setMargins(0, 0, 0, dp(12)); e.setLayoutParams(p); body.addView(e); }
        TextView go = primaryBtn("注册并进入"); body.addView(go);
        Runnable mode = () -> {
            invite.setVisibility(register[0] ? View.VISIBLE : View.GONE);
            go.setText(register[0] ? "注册并进入" : "登录");
            rBtn.setBackground(round(register[0] ? GREEN : LIGHT, 18)); rBtn.setTextColor(register[0] ? 0xFFFFFFFF : INK);
            lBtn.setBackground(round(!register[0] ? GREEN : LIGHT, 18)); lBtn.setTextColor(!register[0] ? 0xFFFFFFFF : INK);
        };
        rBtn.setOnClickListener(v -> { register[0] = true; mode.run(); });
        lBtn.setOnClickListener(v -> { register[0] = false; mode.run(); });
        go.setOnClickListener(v -> {
            String n = nick.getText().toString().trim(), p = pin.getText().toString().trim(), inv = invite.getText().toString().trim();
            if (n.isEmpty() || p.length() < 4) { toast("昵称和至少4位PIN都要填"); return; }
            String err = register[0] ? db.register(n, p, inv) : db.login(n, p);
            if (err != null) { toast(err); return; }
            prefs.edit().putString("nickname", n).putBoolean("admin", db.isAdminAccount(n)).apply();
            toast("欢迎，" + n); invalidateAllTabs(); popOverlay();
        });
        page.addView(scroll(body));
        pushOverlay(page);
    }

    void showPublish() { showPublish(0); }
    void showPublish(long editId) {
        // 发布页（网页版式）：选类型、标题、详细描述、上传照片/视频、标签、可选添加地点、发布
        // editId>0 时为发帖人编辑自己的帖子：预填原内容，保存后更新编辑时间
        final Post editing = editId > 0 ? db.post(editId) : null;
        if (editId > 0 && (editing == null || !editing.author.equals(me()))) { toast("只能编辑自己的帖子"); return; }
        LinearLayout page = col(); page.setBackgroundColor(BG);
        page.addView(topBar(editing != null ? "编辑帖子" : "发布", null));
        LinearLayout body = col(); body.setPadding(dp(16), dp(14), dp(16), dp(24));
        final String[] kind = {editing != null && editing.kind != null && !editing.kind.isEmpty() ? editing.kind : "帖子"};
        final View[] priceRowRef = new View[1];
        LinearLayout chips = row();
        List<TextView> chipViews = new ArrayList<>();
        for (String k : KINDS) {
            TextView c = chip(k, k.equals(kind[0])); c.setPadding(dp(12), dp(7), dp(12), dp(7));
            LinearLayout.LayoutParams p = lp(-2, -2); p.setMargins(0, 0, dp(7), 0); c.setLayoutParams(p);
            c.setOnClickListener(v -> { kind[0] = k; for (TextView x : chipViews) { boolean sel = x.getText().equals(k); x.setBackground(round(sel ? GREEN : LIGHT, 18)); x.setTextColor(sel ? 0xFFFFFFFF : INK); } if (priceRowRef[0] != null) priceRowRef[0].setVisibility("二手交易".equals(k) ? View.VISIBLE : View.GONE); });
            chipViews.add(c); chips.addView(c);
        }
        HorizontalScrollView hsv = new HorizontalScrollView(this); hsv.setHorizontalScrollBarEnabled(false);
        hsv.addView(chips); body.addView(hsv);
        EditText title = input("标题", false);
        if (editing != null) title.setText(editing.title == null ? "" : editing.title);
        LinearLayout.LayoutParams tp = lp(-1, -2); tp.setMargins(0, dp(14), 0, 0); title.setLayoutParams(tp); body.addView(title);
        EditText text = input("详细描述", true);
        if (editing != null) text.setText(editing.body == null ? "" : editing.body);
        LinearLayout.LayoutParams txp = lp(-1, -2); txp.setMargins(0, dp(12), 0, 0); text.setLayoutParams(txp); body.addView(text);
        // 二手交易金额：自己编辑，从 0 开始，最多两位小数（只二手显示）
        LinearLayout priceRow = row(); priceRow.setGravity(Gravity.CENTER_VERTICAL);
        priceRow.setBackground(roundStroke(CARD, 0xFFB9CDBD, 14)); priceRow.setPadding(dp(14), dp(2), dp(14), dp(2));
        TextView yuan = tv("¥", 17, GREEN, true); priceRow.addView(yuan);
        EditText price = new EditText(this);
        price.setHint("金额"); price.setHintTextColor(SUB);
        price.setTextSize(16); price.setTextColor(INK); price.setSingleLine(true);
        price.setBackgroundColor(0x00000000); price.setPadding(dp(8), dp(10), 0, dp(10));
        price.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        price.setFilters(new InputFilter[]{(source, start, end, dest, dstart, dend) -> {
            String next = dest.toString().substring(0, dstart) + source.subSequence(start, end) + dest.toString().substring(dend);
            if (next.isEmpty()) return null;
            return next.matches("\\d*(\\.\\d{0,2})?") ? null : "";
        }});
        String initPrice = editing != null ? formatPrice(editing.price) : "";
        price.setText(initPrice); // 不预填 0，金额框空着自己填
        price.setSelection(price.getText().length());
        LinearLayout.LayoutParams priceP = lp(0, -2); priceP.weight = 1; price.setLayoutParams(priceP);
        priceRow.addView(price);
        LinearLayout.LayoutParams priceRowP = lp(-1, -2); priceRowP.setMargins(0, dp(12), 0, 0); priceRow.setLayoutParams(priceRowP);
        priceRow.setVisibility("二手交易".equals(kind[0]) ? View.VISIBLE : View.GONE);
        priceRowRef[0] = priceRow;
        body.addView(priceRow);
        // 上传照片/视频：九宫格预览 + 添加格（从相册多选，最多9个）
        publishMedia = new ArrayList<>();
        if (editing != null && editing.media != null && !editing.media.isEmpty()) {
            for (String path : editing.media.split("\n")) if (!path.trim().isEmpty()) publishMedia.add(path.trim());
        }
        LinearLayout mediaBox = col(); mediaBox.setPadding(0, dp(14), 0, 0);
        body.addView(mediaBox);
        publishMediaRefresh = () -> {
            mediaBox.removeAllViews();
            int cols = 3, total = publishMedia.size() + (publishMedia.size() < 9 ? 1 : 0);
            for (int r = 0; r * cols < total; r++) {
                LinearLayout line = row(); line.setGravity(Gravity.TOP);
                for (int c = 0; c < cols; c++) {
                    int idx = r * cols + c;
                    FrameLayout cell = new FrameLayout(this);
                    LinearLayout.LayoutParams cellP = lp(0, dp(104)); cellP.weight = 1;
                    cellP.setMargins(dp(c == 0 ? 0 : 4), dp(r == 0 ? 0 : 8), dp(c == cols - 1 ? 0 : 4), 0);
                    cell.setLayoutParams(cellP);
                    if (idx < publishMedia.size()) {
                        String path = publishMedia.get(idx);
                        if (isVideoPath(path)) {
                            // 视频第一帧画面铺满格子，封面上不放任何东西（只有右上删除小圆）
                            ImageView vf = mediaThumb(path, 104);
                            vf.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
                            vf.setOutlineProvider(new ViewOutlineProvider() {
                                public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12)); }
                            });
                            vf.setClipToOutline(true);
                            cell.addView(vf);
                        } else {
                            ImageView iv = mediaThumb(path, 104);
                            iv.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
                            cell.addView(iv);
                        }
                        TextView del = tv("✕", 12, 0xFFFFFFFF, true);
                        del.setGravity(Gravity.CENTER);
                        GradientDrawable dg = new GradientDrawable(); dg.setShape(GradientDrawable.OVAL); dg.setColor(0x99000000);
                        del.setBackground(dg);
                        FrameLayout.LayoutParams delP = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.RIGHT);
                        delP.setMargins(0, dp(5), dp(5), 0); del.setLayoutParams(delP);
                        final int di = idx;
                        del.setOnClickListener(v -> { publishMedia.remove(di); publishMediaRefresh.run(); });
                        cell.addView(del);
                    } else if (idx == publishMedia.size()) {
                        LinearLayout add = col(); add.setGravity(Gravity.CENTER);
                        add.setBackground(roundStroke(CARD, 0xFFB9CDBD, 12));
                        TextView plus = tv("＋", 28, SUB, false); plus.setGravity(Gravity.CENTER); add.addView(plus);
                        TextView hint = tv("照片/视频", 12, SUB, false); hint.setGravity(Gravity.CENTER); add.addView(hint);
                        cell.addView(add, new FrameLayout.LayoutParams(-1, -1));
                        cell.setOnClickListener(v -> pickMedia());
                    }
                    line.addView(cell);
                }
                mediaBox.addView(line);
            }
        };
        publishMediaRefresh.run();
        EditText tags = input("标签", false); // 标签框提示「标签」，用 # 分隔解析不变
        if (editing != null) tags.setText(tagsForEdit(editing.tags));
        LinearLayout.LayoutParams tagP = lp(-1, -2); tagP.setMargins(0, dp(14), 0, 0); tags.setLayoutParams(tagP); body.addView(tags);
        // 地点可选：不默认显示输入框，自己点「添加地点」选了才出现地点标签，没选不显示、也不必填
        final String[] chosenLoc = {editing != null && editing.location != null ? editing.location.trim() : ""};
        LinearLayout locRow = row();
        LinearLayout.LayoutParams locP = lp(-1, -2); locP.setMargins(0, dp(14), 0, 0); locRow.setLayoutParams(locP); body.addView(locRow);
        final Runnable[] renderLoc = new Runnable[1];
        renderLoc[0] = () -> {
            locRow.removeAllViews();
            if (chosenLoc[0].isEmpty()) {
                TextView addLoc = chip("＋ 添加地点", false);
                addLoc.setOnClickListener(v -> showLocationPicker(s -> { chosenLoc[0] = s; renderLoc[0].run(); }));
                locRow.addView(addLoc);
            } else {
                LinearLayout locTag = row();
                locTag.setBackground(round(GREEN, 18));
                locTag.setPadding(dp(12), dp(8), dp(14), dp(8));
                IconView locPinIcon = new IconView(this, "pin", 0xFFFFFFFF);
                locPinIcon.setLayoutParams(lp(dp(16), dp(16))); locTag.addView(locPinIcon);
                TextView locName = tv(chosenLoc[0], 13, 0xFFFFFFFF, true);
                locName.setPadding(dp(4), 0, 0, 0); locTag.addView(locName);
                locTag.setOnClickListener(v -> showLocationPicker(s -> { chosenLoc[0] = s; renderLoc[0].run(); }));
                locRow.addView(locTag);
                TextView delLoc = chip("✕", false);
                LinearLayout.LayoutParams delP = lp(-2, -2); delP.setMargins(dp(8), 0, 0, 0); delLoc.setLayoutParams(delP);
                delLoc.setOnClickListener(v -> { chosenLoc[0] = ""; renderLoc[0].run(); });
                locRow.addView(delLoc);
            }
        };
        renderLoc[0].run();
        TextView go = primaryBtn(editing != null ? "保存" : "发布");
        LinearLayout.LayoutParams gp = lp(-1, -2); gp.setMargins(0, dp(22), 0, 0); go.setLayoutParams(gp); body.addView(go);
        go.setOnClickListener(v -> {
            if (db.isSanctioned(me())) { toast(db.sanctionText(me()) + "，暂时不能发帖"); return; }
            String t = title.getText().toString().trim(), b = text.getText().toString().trim();
            if (t.isEmpty() && b.isEmpty() && publishMedia.isEmpty()) { toast("写点什么再发布"); return; }
            String media = String.join("\n", publishMedia);
            String priceVal = "二手交易".equals(kind[0]) ? formatPrice(price.getText().toString()) : "";
            if ("二手交易".equals(kind[0]) && priceVal.isEmpty()) priceVal = "0.00";
            String tagsVal = parseTags(tags.getText().toString());
            publishMedia = new ArrayList<>(); publishMediaRefresh = null;
            if (editing != null) {
                db.updatePost(editing.id, t.isEmpty() ? b : t, b, kind[0],
                    tagsVal, chosenLoc[0], media, priceVal);
                toast("已保存");
                invalidateTabs(0, 1, 4); pendingScrolls = captureUnderTopScrolls(); popOverlay(); popOverlay(); detailNoSlide = true; showDetail(editing.id);
            } else {
                boolean pending = !isAdmin();
                db.addPost(t.isEmpty() ? b : t, b, me(), kind[0], tagsVal, chosenLoc[0], pending, media, priceVal);
                toast(pending ? "已提交，等待管理员审核" : "已发布"); invalidateTabs(0, 1, 4); popOverlay();
            }
        });
        page.addView(scroll(body));
        pushOverlay(page);
    }

    // 微信式会话时间：今天时分、昨天、周几、月/日、跨年年月日
    String chatListTimeText(long ts) {
        if (ts <= 0) return "";
        java.util.Calendar c = java.util.Calendar.getInstance(); c.setTimeInMillis(ts);
        java.util.Calendar now = java.util.Calendar.getInstance();
        java.util.Calendar yest = java.util.Calendar.getInstance(); yest.add(java.util.Calendar.DAY_OF_YEAR, -1);
        boolean sameDay = c.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)
            && c.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR);
        if (sameDay) return new java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA).format(new java.util.Date(ts));
        boolean isYest = c.get(java.util.Calendar.YEAR) == yest.get(java.util.Calendar.YEAR)
            && c.get(java.util.Calendar.DAY_OF_YEAR) == yest.get(java.util.Calendar.DAY_OF_YEAR);
        if (isYest) return "昨天";
        long diffDays = (now.getTimeInMillis() - ts) / 86400000L;
        if (diffDays >= 0 && diffDays < 7) {
            String[] wk = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
            return wk[c.get(java.util.Calendar.DAY_OF_WEEK) - 1];
        }
        if (c.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR))
            return new java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA).format(new java.util.Date(ts));
        return new java.text.SimpleDateFormat("yyyy/M/d", java.util.Locale.CHINA).format(new java.util.Date(ts));
    }
    // v105 消息页四分区列表：新的关注（谁关注了我，可一键回关）/ 评论（评论、回复、@我的）/
    // 点赞 / 收藏（谁赞了、收藏了我的帖子）。点卡片进帖子详情，点头像进对方主页。
    void renderMessageSection(LinearLayout listBox, String section, Runnable rerender) {
        TextView lab = tv(section, 15, INK, true); lab.setPadding(0, dp(12), 0, dp(10));
        listBox.addView(lab);
        List<Notice> notices = db.notices(me(), section);
        if (notices.isEmpty()) {
            String empty = "新的关注".equals(section) ? "还没有人关注你"
                : "评论".equals(section) ? "还没有评论、回复或 @ 你的消息"
                : "点赞".equals(section) ? "还没有人点赞你的帖子" : "还没有人收藏你的帖子";
            TextView e = tv(empty, 15, SUB, false);
            e.setGravity(Gravity.CENTER); e.setPadding(0, dp(40), 0, dp(40));
            listBox.addView(e);
            return;
        }
        for (Notice n : notices) {
            LinearLayout card = row();
            card.setBackground(softCard(16)); card.setElevation(0);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams cp = lp(-1, -2); cp.setMargins(0, 0, 0, dp(10)); card.setLayoutParams(cp);
            View av = avatar(n.actor.isEmpty() ? "?" : n.actor, 48);
            if (!n.actor.isEmpty()) av.setOnClickListener(v -> showProfile(n.actor));
            card.addView(av);
            LinearLayout info = col(); info.setPadding(dp(12), 0, dp(8), 0);
            LinearLayout nameRow = row();
            TextView nm = tv(n.actor.isEmpty() ? "历史记录" : displayName(n.actor), 15, INK, true);
            nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nmP = lp(0, -2); nmP.weight = 1; nm.setLayoutParams(nmP);
            nameRow.addView(nm);
            String timeText = chatListTimeText(n.ts);
            if (!timeText.isEmpty()) {
                TextView timeTv = tv(timeText, 12, SUB, false); timeTv.setSingleLine(true);
                nameRow.addView(timeTv);
            }
            info.addView(nameRow);
            TextView act = tv(n.action, 13, SUB, false);
            act.setPadding(0, dp(3), 0, 0);
            info.addView(act);
            if (!n.body.isEmpty()) {
                TextView bodyTv = tv(n.body, 14, INK, false);
                bodyTv.setMaxLines(2); bodyTv.setEllipsize(TextUtils.TruncateAt.END);
                bodyTv.setPadding(0, dp(4), 0, 0);
                info.addView(bodyTv);
            }
            if (!n.title.isEmpty()) {
                TextView titleTv = tv("《" + n.title + "》", 13, SUB, false);
                titleTv.setSingleLine(true); titleTv.setEllipsize(TextUtils.TruncateAt.END);
                titleTv.setPadding(0, dp(4), 0, 0);
                info.addView(titleTv);
            }
            LinearLayout.LayoutParams ip = lp(0, -2); ip.weight = 1; info.setLayoutParams(ip);
            card.addView(info);
            if ("新的关注".equals(section) && !n.actor.isEmpty() && !n.actor.equals(me())) {
                final boolean[] fol = {db.isFollowing(me(), n.actor)};
                TextView pill = tv("", 13, 0xFFFFFFFF, true);
                pill.setGravity(Gravity.CENTER); pill.setPadding(dp(16), dp(7), dp(16), dp(7));
                Runnable style = () -> {
                    pill.setText(fol[0] ? "互关" : "回关");
                    pill.setTextColor(fol[0] ? GREEN : 0xFFFFFFFF);
                    pill.setBackground(round(fol[0] ? LIGHT : GREEN, 16));
                };
                style.run();
                pill.setOnClickListener(v -> {
                    db.toggleFollow(me(), n.actor); fol[0] = !fol[0];
                    style.run(); bounce(pill);
                    toast(fol[0] ? "已回关 " + displayName(n.actor) : "已取消关注");
                    invalidateTabs(1, 4);
                });
                card.addView(pill);
            } else if (n.postId > 0) {
                card.addView(tv("›", 20, SUB, false));
            }
            if (n.postId > 0) card.setOnClickListener(v -> showDetail(n.postId));
            else if (!n.actor.isEmpty()) card.setOnClickListener(v -> showProfile(n.actor));
            listBox.addView(card);
        }
    }

    View messagesView() {
        LinearLayout page = col(); page.setPadding(dp(16), dp(14), dp(16), dp(16));
        page.addView(tv("消息", 22, INK, true));
        // v103 建群 / 输入相同代码进群聊（微信式入口，消息页顶部）
        LinearLayout groupActions = row();
        LinearLayout.LayoutParams gaP = lp(-1, -2); gaP.setMargins(0, dp(12), 0, 0); groupActions.setLayoutParams(gaP);
        TextView createGroupBtn = tv("＋ 建群", 15, 0xFFFFFFFF, true);
        createGroupBtn.setGravity(Gravity.CENTER);
        createGroupBtn.setBackground(round(GREEN, 16));
        createGroupBtn.setPadding(dp(12), dp(11), dp(12), dp(11));
        LinearLayout.LayoutParams cgP = lp(0, -2); cgP.weight = 1; cgP.setMargins(0, 0, dp(6), 0);
        createGroupBtn.setLayoutParams(cgP);
        createGroupBtn.setOnClickListener(v -> { if (loggedIn()) showCreateGroupSheet(); else showLogin(); });
        groupActions.addView(createGroupBtn);
        TextView joinGroupBtn = tv("输入代码进群聊", 15, GREEN, true);
        joinGroupBtn.setGravity(Gravity.CENTER);
        joinGroupBtn.setBackground(roundStroke(0xFFFFFFFF, 0xFFB9CDBD, 16));
        joinGroupBtn.setPadding(dp(12), dp(11), dp(12), dp(11));
        LinearLayout.LayoutParams jgP = lp(0, -2); jgP.weight = 1; jgP.setMargins(dp(6), 0, 0, 0);
        joinGroupBtn.setLayoutParams(jgP);
        joinGroupBtn.setOnClickListener(v -> { if (loggedIn()) showJoinGroupSheet(); else showLogin(); });
        groupActions.addView(joinGroupBtn);
        page.addView(groupActions);
        LinearLayout listBox = col();
        // v105 四分区真能点：点开看对应列表（选中变绿），再点已选分区回好友会话列表。
        // 旧版只弹「暂无新消息」提示，真机测试指出都要能点。
        LinearLayout seg = row(); seg.setPadding(0, dp(12), 0, dp(8));
        final Runnable[] renderHolder = new Runnable[1];
        final java.util.Map<String, TextView> segChips = new java.util.LinkedHashMap<>();
        for (String s : new String[]{"新的关注", "评论", "点赞", "收藏"}) {
            TextView c = chip(s, s.equals(messagesSection));
            LinearLayout.LayoutParams p = lp(-2, -2); p.setMargins(0, 0, dp(6), 0); c.setLayoutParams(p);
            c.setOnClickListener(v -> {
                if (!loggedIn()) { showLogin(); return; }
                messagesSection = s.equals(messagesSection) ? "" : s;
                vibrate();
                if (renderHolder[0] != null) renderHolder[0].run();
            });
            segChips.put(s, c); seg.addView(c);
        }
        HorizontalScrollView hsv = new HorizontalScrollView(this); hsv.setHorizontalScrollBarEnabled(false); hsv.setVerticalScrollBarEnabled(false); hsv.addView(seg);
        // v99 消息页搜索框：搜好友名字找账号、搜 ID 添加好友（关注胶囊，
        // 互关后可继续私信）；点卡片进主页。搜索时隐藏四分区，清空恢复会话列表。
        Runnable render = () -> {
            listBox.removeAllViews();
            for (java.util.Map.Entry<String, TextView> e : segChips.entrySet()) {
                boolean sel = e.getKey().equals(messagesSection);
                e.getValue().setTextColor(sel ? 0xFFFFFFFF : INK);
                e.getValue().setBackground(round(sel ? GREEN : LIGHT, 20));
            }
            boolean searching = !messagesQuery.isEmpty();
            hsv.setVisibility(searching ? View.GONE : View.VISIBLE);
            if (searching) {
                List<String> found = searchUsers(messagesQuery, true); // v100 搜自己名字/ID 也出自己卡片
                if (found.isEmpty()) {
                    TextView e = tv("没有找到这个好友，换名字或 ID 试试", 15, SUB, false);
                    e.setGravity(Gravity.CENTER); e.setPadding(0, dp(40), 0, dp(40));
                    listBox.addView(e);
                } else {
                    TextView lab = tv("搜索结果", 15, INK, true); lab.setPadding(0, dp(12), 0, dp(10));
                    listBox.addView(lab);
                    for (String name : found) listBox.addView(userSearchCard(name, true));
                }
                return;
            }
            if (!messagesSection.isEmpty()) {
                renderMessageSection(listBox, messagesSection, renderHolder[0]);
                return;
            }
            java.util.List<String> peers = new ArrayList<>();
            for (String peer : db.peers(me()))
                if (!prefs.getBoolean(acctKey("hidden_chat_", peer), false)) peers.add(peer);
            // 置顶的聊天排最前面
            java.util.Collections.sort(peers, (a, b) ->
                Boolean.compare(prefs.getBoolean(acctKey("chat_pin_", b), false), prefs.getBoolean(acctKey("chat_pin_", a), false)));
            for (String peer : peers) {
                boolean pinnedChat = prefs.getBoolean(acctKey("chat_pin_", peer), false);
                boolean unread = prefs.getBoolean(acctKey("unread_chat_", peer), false);
                LinearLayout line = row();
                line.setClipChildren(false); line.setClipToPadding(false);
                line.setBackground(pinnedChat ? roundStroke(0xFFEAF4EE, 0xFFCFE4D6, 16) : softCard(16));
                line.setPadding(dp(14), dp(12), dp(14), dp(12));
                LinearLayout.LayoutParams p = lp(-1, -2); p.setMargins(0, dp(10), 0, 0); line.setLayoutParams(p);
                FrameLayout avBox = new FrameLayout(this);
                avBox.setClipChildren(false); avBox.setClipToPadding(false);
                avBox.addView(avatar(peer, 44), new FrameLayout.LayoutParams(dp(44), dp(44)));
                if (unread) {
                    FrameLayout.LayoutParams dotP = new FrameLayout.LayoutParams(-2, dp(18), Gravity.TOP | Gravity.END);
                    dotP.setMargins(0, -dp(5), -dp(7), 0);
                    avBox.addView(unreadBadge(unreadCountFor(me(), peer)), dotP);
                }
                line.addView(avBox);
                LinearLayout cc = col(); cc.setPadding(dp(12), 0, 0, 0);
                LinearLayout nameRow = row();
                nameRow.addView(tv(displayName(peer), 15, INK, true));
                if (isGroupPeer(peer)) {
                    TextView groupTag = tv("群聊 · " + db.groupMemberCount(groupCodeOf(peer)) + "人", 11, GREEN, true);
                    groupTag.setBackground(round(LIGHT, 8)); groupTag.setPadding(dp(6), dp(2), dp(6), dp(2));
                    LinearLayout.LayoutParams gtP = lp(-2, -2); gtP.setMargins(dp(8), 0, 0, 0);
                    groupTag.setLayoutParams(gtP); nameRow.addView(groupTag);
                }
                if (pinnedChat) {
                    TextView pinTag = tv("置顶", 11, GREEN, true);
                    pinTag.setBackground(round(LIGHT, 8)); pinTag.setPadding(dp(6), dp(2), dp(6), dp(2));
                    LinearLayout.LayoutParams pinP = lp(-2, -2); pinP.setMargins(dp(8), 0, 0, 0);
                    pinTag.setLayoutParams(pinP); nameRow.addView(pinTag);
                }
                View nameSpacer = new View(this);
                LinearLayout.LayoutParams nsP = lp(0, 1); nsP.weight = 1; nameSpacer.setLayoutParams(nsP);
                nameRow.addView(nameSpacer);
                String timeText = chatListTimeText(db.lastMessageTs(me(), peer));
                if (!timeText.isEmpty()) {
                    TextView timeTv = tv(timeText, 12, SUB, false);
                    timeTv.setSingleLine(true);
                    nameRow.addView(timeTv);
                }
                cc.addView(nameRow);
                String lastText = db.lastMessage(me(), peer);
                TextView last = tv(lastText.isEmpty() ? "暂无聊天记录，点开聊聊" : lastText, 13, unread ? INK : SUB, unread);
                last.setSingleLine(true); last.setEllipsize(TextUtils.TruncateAt.END); last.setPadding(0, dp(3), 0, 0);
                cc.addView(last);
                LinearLayout.LayoutParams ccP = lp(0, -2); ccP.weight = 1; cc.setLayoutParams(ccP);
                line.addView(cc);
                line.setOnClickListener(v -> { if (loggedIn()) showChat(peer); else showLogin(); });
                // 长按会话出微信式菜单：标为未读/置顶该聊天/不显示该聊天/删除该聊天
                line.setOnLongClickListener(v -> { vibrate(); showChatLongPressMenu(peer, line); return true; });
                listBox.addView(line);
            }
        };
        renderHolder[0] = render;
        LinearLayout msgSearch = searchBar("搜好友名字或 ID", messagesQuery,
            q -> { messagesQuery = q; render.run(); });
        LinearLayout.LayoutParams msp = lp(-1, dp(46)); msp.setMargins(0, dp(12), 0, 0);
        msgSearch.setLayoutParams(msp);
        page.addView(msgSearch);
        page.addView(hsv);
        page.addView(listBox);
        render.run();
        return scroll(page);
    }

    void refreshMessagesTab() {
        invalidateTabs(3);
        if (overlays.isEmpty() && tab == 3) showTab(3);
    }
    // 消息列表长按菜单（微信式白卡浮层）：标为未读/置顶该聊天/不显示该聊天/删除该聊天
    void showChatLongPressMenu(String peer, View anchorLine) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x00000000); // 长按画面不变暗（v70）
        LinearLayout menu = col();
        menu.setBackground(round(0xFFFFFFFF, 4));
        menu.setElevation(dp(6));
        menu.setClipToOutline(true);
        boolean unread = prefs.getBoolean(acctKey("unread_chat_", peer), false);
        boolean pinnedChat = prefs.getBoolean(acctKey("chat_pin_", peer), false);
        String[] labels = {unread ? "标为已读" : "标为未读",
            pinnedChat ? "取消置顶" : "置顶该聊天", "不显示该聊天", "删除该聊天"};
        final Runnable[] closer = new Runnable[1];
        for (String label : labels) {
            TextView opt = tv(label, 16, 0xFF111111, false);
            opt.setPadding(dp(20), dp(15), dp(28), dp(15));
            pressBg(opt);
            opt.setOnClickListener(v -> {
                if (closer[0] != null) closer[0].run();
                SharedPreferences.Editor ed = prefs.edit();
                if (label.equals("标为未读")) { ed.putBoolean(acctKey("unread_chat_", peer), true); if (prefs.getInt(acctKey("unread_count_", peer), 0) < 1) ed.putInt(acctKey("unread_count_", peer), 1); toast("已标为未读"); }
                else if (label.equals("标为已读")) { ed.remove(acctKey("unread_chat_", peer)).remove(acctKey("unread_count_", peer)); toast("已标为已读"); }
                else if (label.equals("置顶该聊天")) { ed.putBoolean(acctKey("chat_pin_", peer), true); toast("已置顶该聊天"); }
                else if (label.equals("取消置顶")) { ed.remove(acctKey("chat_pin_", peer)); toast("已取消置顶"); }
                else if (label.equals("不显示该聊天")) { ed.putBoolean(acctKey("hidden_chat_", peer), true); toast("已不显示该聊天，聊天记录保留"); }
                else if (label.equals("删除该聊天")) {
                    // 删除该聊天不等于删除好友：只清空全部聊天记录并从消息界面隐藏，
                    // 关注关系、备注、置顶/免打扰/提醒/背景都保留；有新消息会重新显示。
                    db.clearMessages(me(), peer);
                    ed.putBoolean(acctKey("deleted_chat_", peer), true)
                        .remove(acctKey("unread_chat_", peer)).remove(acctKey("unread_count_", peer)).remove(acctKey("hidden_chat_", peer));
                    toast("已删除该聊天，好友还在");
                }
                ed.apply();
                new android.os.Handler().postDelayed(this::refreshMessagesTab, 160);
            });
            menu.addView(opt);
        }
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int menuW = dp(196);
        // v111 长按靠下的会话「删除该聊天」没了（真机测试截图）：菜单其实有四项，
        // 但旧版 y 只按被长按行顶部往下排、从不做底部限位，靠下的会话长按时
        // 第四项被顶到屏幕/底部导航下面，看不见也点不到。改先量菜单真实高度，
        // 再把 y 夹进可用区（底部导航上方留 8dp），放不下就整张菜单上移，
        // 四项（标为未读/置顶/不显示/删除该聊天）永远完整露出。
        menu.measure(View.MeasureSpec.makeMeasureSpec(menuW, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int menuH = menu.getMeasuredHeight();
        int[] lineLoc = new int[2]; anchorLine.getLocationOnScreen(lineLoc);
        int[] rootLoc = new int[2]; root.getLocationOnScreen(rootLoc);
        int x = Math.min(Math.max(dp(16), lineLoc[0] - rootLoc[0] - root.getPaddingLeft() + dp(110)), screenW - menuW - dp(12));
        int anchorY = lineLoc[1] - rootLoc[1] - root.getPaddingTop() - dp(6); // v87 同长按菜单坐标扣 root padding
        int availH = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
        int navH = (navBar != null && navBar.getVisibility() == View.VISIBLE) ? navBar.getHeight() : 0;
        int maxY = Math.max(dp(8), availH - navH - menuH - dp(8));
        int y = Math.min(Math.max(dp(8), anchorY), maxY);
        FrameLayout.LayoutParams menuP = new FrameLayout.LayoutParams(menuW, -2);
        menuP.setMargins(x, y, 0, 0);
        dim.addView(menu, menuP);
        final boolean[] menuClosing = {false};
        closer[0] = () -> {
            if (menuClosing[0]) return; menuClosing[0] = true;
            if (activeSheetClose == closer[0]) activeSheetClose = null;
            dim.animate().alpha(0f).setDuration(150).start();
            menu.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setDuration(150)
                .withEndAction(() -> { overlays.remove(dim); root.removeView(dim); updateAuditFab(); }).start();
        };
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        menu.setOnClickListener(v -> {});
        pushOverlay(dim);
        dim.setAlpha(0f); menu.setAlpha(0f);
        menu.setScaleX(0.92f); menu.setScaleY(0.92f);
        menu.setPivotX(menuW * 0.3f);
        menu.setPivotY(Math.max(0, Math.min(menuH, anchorY - y))); // 菜单上移时缩放原点仍贴被长按行
        dim.animate().alpha(1f).setDuration(160).start();
        menu.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220)
            .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
    }

    boolean canSendChat(String peer, boolean toastIt) {
        if (db.isSanctioned(me())) { if (toastIt) toast(db.sanctionText(me()) + "，暂时不能发消息"); return false; }
        if (isGroupPeer(peer)) {
            Group g = db.groupByCode(groupCodeOf(peer));
            if (g == null) { if (toastIt) toast("这个群聊不存在了"); return false; }
            if (!db.isGroupMember(g.code, me())) { if (toastIt) toast("你不在这个群里，输入代码加入后才能发消息"); return false; }
            if (g.muted && !g.owner.equals(me())) { if (toastIt) toast("群主已开启全员禁言"); return false; }
            return true;
        }
        if (prefs.getBoolean(acctKey("blocked_", peer), false)) { if (toastIt) toast("已拉黑对方，解除后才能私信"); return false; }
        // 互关规则：未互关只能先发一条（本地示例同学视为已互关）
        if (peer.contains("示例") || db.mutual(me(), peer) || db.myMessageCount(me(), peer) < 1) return true;
        if (toastIt) toast("互关后才能继续私信");
        return false;
    }

    // 转发帖子气泡：有照片/视频才显示封面（第一张/第一帧），没上传不显示彩色区；卡片任意区域点进详情
    View forwardBubble(Msg m) {
        Post fp = null;
        if ("forward".equals(m.kind) && m.media != null && !m.media.isEmpty()) {
            try { fp = db.post(Long.parseLong(m.media.trim())); } catch (Exception ignored) {}
        }
        String title = fp != null ? fp.title : "";
        String bodyText = fp != null && fp.body != null ? fp.body : "";
        if (fp == null && m.body != null && m.body.startsWith("[转发帖子] ")) {
            // 旧版转发消息兼容：按标题找帖子，找不到也显示标题正文
            String rest = m.body.substring("[转发帖子] ".length());
            int nl = rest.indexOf('\n');
            title = nl >= 0 ? rest.substring(0, nl) : rest;
            bodyText = nl >= 0 ? rest.substring(nl + 1) : "";
            for (Post cand : db.posts(null, title, null)) if (cand.title.equals(title)) { fp = cand; break; }
            if (fp != null && bodyText.isEmpty() && fp.body != null) bodyText = fp.body;
        }
        LinearLayout card = col();
        card.setBackground(roundStroke(0xFFFFFFFF, 0xFFDCDCDC, 8));
        card.setElevation(0); card.setClipToOutline(true); // v87 转发气泡不要阴影
        LinearLayout top = row(); top.setGravity(Gravity.TOP);
        top.setPadding(dp(12), dp(11), dp(12), dp(10));
        LinearLayout texts = col();
        TextView tt = tv(title, 15, INK, true);
        tt.setMaxLines(2); tt.setEllipsize(TextUtils.TruncateAt.END); tt.setLineSpacing(dp(2), 1f);
        texts.addView(tt);
        if (!bodyText.isEmpty()) {
            TextView bt = tv(bodyText, 13, 0xFF888888, false);
            bt.setMaxLines(2); bt.setEllipsize(TextUtils.TruncateAt.END); bt.setLineSpacing(dp(2), 1f);
            bt.setPadding(0, dp(5), 0, 0); texts.addView(bt);
        }
        LinearLayout.LayoutParams textsP = lp(0, -2); textsP.weight = 1; texts.setLayoutParams(textsP);
        top.addView(texts);
        // 封面：上传了照片显示第一张、视频显示第一帧画面；没上传照片/视频就不显示彩色区域
        String coverPath = null;
        if (fp != null && fp.media != null && !fp.media.isEmpty())
            for (String mp : fp.media.split("\n")) if (!mp.trim().isEmpty()) { coverPath = mp.trim(); break; }
        if (coverPath != null) {
            ImageView civ = mediaThumb(coverPath, 66); // 视频取第一帧，不带播放钮覆盖
            civ.setOutlineProvider(new ViewOutlineProvider() {
                public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(6)); }
            });
            civ.setClipToOutline(true);
            LinearLayout.LayoutParams coverP = lp(dp(54), dp(54)); coverP.setMargins(dp(10), 0, 0, 0);
            civ.setLayoutParams(coverP);
            top.addView(civ);
        }
        card.addView(top);
        View div = new View(this); div.setBackgroundColor(0xFFEDEDED);
        div.setLayoutParams(lp(-1, Math.max(1, dp(1) / 2))); card.addView(div);
        TextView foot = tv("校园论坛帖子", 11, 0xFF999999, false);
        foot.setPadding(dp(12), dp(6), dp(12), dp(7)); card.addView(foot);
        card.setLayoutParams(lp(dp(238), -2));
        final Post target = fp;
        View.OnClickListener openPost = v -> {
            if (target != null && db.post(target.id) != null) showDetail(target.id);
            else toast("帖子已被删除");
        };
        card.setOnClickListener(openPost);
        // 卡片任意区域（标题/正文/封面/底部）都能点进帖子，子控件不吞点击
        java.util.ArrayDeque<View> stack = new java.util.ArrayDeque<>();
        stack.push(card);
        while (!stack.isEmpty()) {
            View cur = stack.pop();
            cur.setOnClickListener(openPost);
            if (cur instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) cur;
                for (int i = 0; i < g.getChildCount(); i++) stack.push(g.getChildAt(i));
            }
        }
        return card;
    }


    // 私信长按（v69）：自己和对方的气泡都可长按，黑色大圆角菜单图标在上文字在下，
    // 小三角指向气泡。普通气泡：复制/转发/引用/删除/选择/多选，自己发的再加撤回；
    // 语音气泡只留引用（自己的加撤回），不要语音转文字。
    String stripQuoteBody(String body) {
        if (body != null && body.startsWith("\u0001Q\u0001")) {
            int sep = body.indexOf('\u0001', 3);
            if (sep >= 0) return body.substring(sep + 1);
        }
        return body == null ? "" : body;
    }
    String quoteOfBody(String body) {
        if (body != null && body.startsWith("\u0001Q\u0001")) {
            int sep = body.indexOf('\u0001', 3);
            if (sep >= 0) return body.substring(3, sep);
        }
        return null;
    }
    String msgText(Msg m) {
        if ("voice".equals(m.kind)) return "[语音] " + Math.max(1, m.dur) + "\"";
        if ("image".equals(m.kind)) return "[照片]";
        if ("video".equals(m.kind)) return "[视频]";
        if ("call".equals(m.kind)) return "已取消 · " + (("video".equals(m.media) || (m.body != null && m.body.contains("视频"))) ? "视频通话" : "语音通话");
        if ("forward".equals(m.kind)) return "[帖子] " + stripQuoteBody(m.body);
        if ("merged".equals(m.kind)) return "[聊天记录] " + mergedTitleOf(m.body);
        return stripQuoteBody(m.body);
    }
    void copyChatText(String text) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("消息", text == null ? "" : text));
        toast("已复制");
    }
    void setLongPressRecursive(View v, View.OnLongClickListener l) {
        v.setOnLongClickListener(l);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) setLongPressRecursive(g.getChildAt(i), l);
        }
    }
    void setClickRecursive(View v, View.OnClickListener l) {
        v.setOnClickListener(l);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) setClickRecursive(g.getChildAt(i), l);
        }
    }
    void setTouchRecursive(View v, View.OnTouchListener l) {
        v.setOnTouchListener(l);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) setTouchRecursive(g.getChildAt(i), l);
        }
    }
    // 转发一条/多条私信给好友：选人弹层，选完原样发过去（种类/媒体/时长都保留）
    void showMsgForwardPicker(java.util.List<Msg> msgs, Runnable after) {
        showMsgForwardPicker(msgs, after, null);
    }
    // mergedBody 非空 = 合并转发：选完只发一条「聊天记录」卡片；为空 = 逐条转发
    void showMsgForwardPicker(java.util.List<Msg> msgs, Runnable after, String mergedBody) {
        if (!loggedIn()) { showLogin(); return; }
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20));
        sheet.setClipToOutline(true);
        sheet.setPadding(dp(16), dp(10), dp(16), dp(26));
        View grab = new View(this);
        grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(10));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        TextView title = tv(mergedBody != null ? "合并转发给好友"
            : msgs.size() > 1 ? "逐条转发 " + msgs.size() + " 条消息给好友" : "转发给好友", 16, INK, true);
        title.setPadding(0, 0, 0, dp(8)); sheet.addView(title);
        LinearLayout list = col();
        java.util.List<String> names = new ArrayList<>();
        for (String gc : db.myGroupCodes(me())) names.add(groupKey(gc)); // v103 也能转发到群聊
        names.addAll(db.mentionCandidates(me()));
        if (names.isEmpty()) {
            TextView e = tv("还没有可以转发的好友", 14, SUB, false);
            e.setGravity(Gravity.CENTER); e.setPadding(0, dp(22), 0, dp(22)); list.addView(e);
        }
        final Runnable[] closer = new Runnable[1];
        int idx = 0;
        for (String name : names) {
            if (idx++ > 0) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F2F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(52), 0, 0, 0); div.setLayoutParams(divP); list.addView(div);
            }
            LinearLayout line = row(); line.setPadding(0, dp(9), 0, dp(9));
            line.addView(avatar(name, 40));
            TextView nm = tv(displayName(name), 15, INK, false);
            nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
            nm.setPadding(dp(12), 0, 0, 0);
            LinearLayout.LayoutParams nmP = lp(0, -2); nmP.weight = 1; nm.setLayoutParams(nmP);
            line.addView(nm);
            pressBg(line);
            line.setOnClickListener(v -> {
                if (!canSendChat(name, true)) return;
                if (mergedBody != null) db.addMessage(me(), name, mergedBody, true, "merged", "", 0);
                else for (Msg m : msgs) db.addMessage(me(), name, m.body, true, m.kind, m.media, m.dur);
                invalidateTabs(3);
                toast((mergedBody != null ? "已合并转发给 " : "已转发给 ") + displayName(name));
                if (closer[0] != null) closer[0].run();
                if (after != null) new android.os.Handler().postDelayed(after, 340);
            });
            list.addView(line);
        }
        ScrollView fsv = new ScrollView(this); fsv.addView(list);
        fsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        fsv.setVerticalScrollBarEnabled(false); fsv.setScrollbarFadingEnabled(false);
        int listH = names.isEmpty() ? dp(80) : names.size() * dp(59);
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.62f);
        fsv.setLayoutParams(lp(-1, Math.min(listH, maxH)));
        sheet.addView(fsv);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }

    // ===== v104 合并转发 + 生成长图（微信式）=====
    static final String MERGED_PREFIX = "\u0001MERGED\u0001";
    org.json.JSONObject mergedJson(String body) {
        if (body == null || !body.startsWith(MERGED_PREFIX)) return null;
        try { return new org.json.JSONObject(body.substring(MERGED_PREFIX.length())); }
        catch (Exception e) { return null; }
    }
    String mergedTitleOf(String body) {
        org.json.JSONObject o = mergedJson(body);
        String t = o == null ? "" : o.optString("title", "");
        return t.isEmpty() ? "聊天记录" : t;
    }
    java.util.List<Msg> mergedItems(String body) {
        java.util.List<Msg> out = new ArrayList<>();
        org.json.JSONObject o = mergedJson(body);
        if (o == null) return out;
        org.json.JSONArray arr = o.optJSONArray("items");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            org.json.JSONObject it = arr.optJSONObject(i);
            if (it == null) continue;
            Msg m = new Msg();
            m.sender = it.optString("s", "");
            m.mine = it.optInt("r", 0) == 1;
            m.kind = it.optString("k", "text"); if (m.kind.isEmpty()) m.kind = "text";
            m.body = it.optString("b", "");
            m.media = it.optString("md", "");
            m.dur = it.optInt("d", 0);
            m.ts = it.optLong("ts", 0);
            out.add(m);
        }
        return out;
    }
    String mergedSenderLabel(String peer, Msg m) {
        if (m.mine) return me();
        if (isGroupPeer(peer)) return groupMemberDisplay(peer, m.sender == null || m.sender.isEmpty() ? peer : m.sender);
        return displayName(peer);
    }
    String buildMergedBody(String peer, java.util.List<Msg> msgs) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("title", isGroupPeer(peer) ? displayName(peer) + "的群聊记录"
                : me() + "和" + displayName(peer) + "的聊天记录");
            org.json.JSONArray arr = new org.json.JSONArray();
            for (Msg m : msgs) {
                org.json.JSONObject it = new org.json.JSONObject();
                it.put("s", mergedSenderLabel(peer, m));
                it.put("r", m.mine ? 1 : 0);
                it.put("k", m.kind == null ? "text" : m.kind);
                it.put("b", m.body == null ? "" : m.body);
                it.put("md", m.media == null ? "" : m.media);
                it.put("d", m.dur);
                it.put("ts", m.ts);
                arr.put(it);
            }
            o.put("items", arr);
            return MERGED_PREFIX + o.toString();
        } catch (Exception e) { return MERGED_PREFIX + "{\"title\":\"聊天记录\",\"items\":[]}"; }
    }
    // 合并转发卡片（微信式）：白卡标题 + 前几条预览 + 底部「聊天记录」，点开看全部
    View mergedBubble(Msg m) {
        LinearLayout card = col();
        card.setBackground(roundStroke(0xFFFFFFFF, 0xFFDCDCDC, 8));
        card.setElevation(0); card.setClipToOutline(true);
        LinearLayout top = col();
        top.setPadding(dp(12), dp(11), dp(12), dp(10));
        TextView tt = tv(mergedTitleOf(m.body), 15, INK, true);
        tt.setSingleLine(true); tt.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(tt);
        java.util.List<Msg> items = mergedItems(m.body);
        for (int i = 0; i < Math.min(4, items.size()); i++) {
            Msg it = items.get(i);
            TextView pv = tv(it.sender + "：" + msgText(it), 13, 0xFF888888, false);
            pv.setSingleLine(true); pv.setEllipsize(TextUtils.TruncateAt.END);
            pv.setPadding(0, dp(i == 0 ? 6 : 3), 0, 0);
            top.addView(pv);
        }
        if (items.isEmpty()) {
            TextView pv = tv("暂无内容", 13, 0xFF888888, false);
            pv.setPadding(0, dp(6), 0, 0); top.addView(pv);
        }
        card.addView(top);
        View div = new View(this); div.setBackgroundColor(0xFFEDEDED);
        div.setLayoutParams(lp(-1, Math.max(1, dp(1) / 2))); card.addView(div);
        TextView foot = tv("聊天记录", 11, 0xFF999999, false);
        foot.setPadding(dp(12), dp(6), dp(12), dp(7)); card.addView(foot);
        card.setLayoutParams(lp(dp(250), -2));
        View.OnClickListener open = v -> showMergedDetail(m);
        java.util.ArrayDeque<View> stack = new java.util.ArrayDeque<>();
        stack.push(card);
        while (!stack.isEmpty()) {
            View cur = stack.pop();
            cur.setOnClickListener(open);
            if (cur instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) cur;
                for (int i = 0; i < g.getChildCount(); i++) stack.push(g.getChildAt(i));
            }
        }
        return card;
    }
    void showMergedDetail(Msg m) {
        final String title = mergedTitleOf(m.body);
        final java.util.List<Msg> items = mergedItems(m.body);
        LinearLayout page = col(); page.setBackgroundColor(0xFFEFF2EF);
        FrameLayout bar = new FrameLayout(this); bar.setBackgroundColor(BG);
        bar.setPadding(dp(6), dp(6), dp(10), dp(6));
        FrameLayout back = backBtn(); back.setOnClickListener(v -> popOverlay());
        bar.addView(back, new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.LEFT | Gravity.CENTER_VERTICAL));
        TextView t = tv(title, 16, INK, true); t.setGravity(Gravity.CENTER);
        t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        tp.setMargins(dp(48), 0, dp(48), 0); t.setLayoutParams(tp); bar.addView(t);
        page.addView(bar);
        final ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true); iv.setScaleType(ImageView.ScaleType.FIT_XY);
        iv.setLayoutParams(lp(-1, -2));
        TextView loading = tv("正在打开聊天记录…", 14, SUB, false);
        loading.setGravity(Gravity.CENTER); loading.setPadding(0, dp(40), 0, dp(40));
        LinearLayout inner = col(); inner.addView(loading); inner.addView(iv);
        ScrollView sv = scroll(inner); sv.setLayoutParams(lp(-1, 0));
        ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        page.addView(sv);
        final Bitmap[] holder = new Bitmap[1];
        TextView saveBtn = tv("保存长图", 15, 0xFFFFFFFF, true);
        saveBtn.setGravity(Gravity.CENTER); saveBtn.setBackground(round(GREEN, 22));
        saveBtn.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams sbP = lp(-1, -2); sbP.setMargins(dp(16), dp(10), dp(16), dp(16));
        saveBtn.setLayoutParams(sbP);
        saveBtn.setOnClickListener(v -> {
            if (holder[0] == null) { toast("还在生成，稍等一下"); return; }
            new Thread(() -> {
                boolean ok = saveBitmapToGallery(holder[0], "聊天记录");
                runOnUiThread(() -> toast(ok ? "已保存到手机相册" : "保存失败，换个方式试试"));
            }).start();
        });
        page.addView(saveBtn);
        pushOverlay(page);
        new Thread(() -> {
            Bitmap bm = renderChatLongImage(title, null, items);
            holder[0] = bm;
            runOnUiThread(() -> { loading.setVisibility(View.GONE); if (bm != null) iv.setImageBitmap(bm); });
        }).start();
    }
    // 多选点转发先选方式（微信式）：逐条转发 / 合并转发
    void showForwardModeChoice(String peer, java.util.List<Msg> picked, Runnable after) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setPadding(dp(12), 0, dp(12), dp(14));
        LinearLayout card = col(); card.setBackground(softCard(22)); softElev(card, 10);
        final Runnable[] closer = new Runnable[1];
        String[][] opts = {
            {"逐条转发", picked.size() + " 条消息一条一条发过去"},
            {"合并转发", "打包成一条「聊天记录」发过去"}};
        for (int i = 0; i < opts.length; i++) {
            final int idx = i;
            if (i > 0) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F3F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(16), 0, 0, 0); div.setLayoutParams(divP); card.addView(div);
            }
            LinearLayout line = col(); line.setPadding(dp(16), dp(14), dp(16), dp(14));
            line.addView(tv(opts[i][0], 16, INK, false));
            TextView sub = tv(opts[i][1], 12, SUB, false); sub.setPadding(0, dp(3), 0, 0);
            line.addView(sub);
            pressBg(line);
            line.setOnClickListener(v -> {
                if (closer[0] != null) closer[0].run();
                new android.os.Handler().postDelayed(() -> {
                    if (idx == 0) showMsgForwardPicker(picked, after);
                    else showMsgForwardPicker(picked, after, buildMergedBody(peer, picked));
                }, 260);
            });
            card.addView(line);
        }
        sheet.addView(card);
        TextView cancel = tv("取消", 16, INK, true);
        cancel.setGravity(Gravity.CENTER); cancel.setBackground(softCard(22)); softElev(cancel, 6);
        cancel.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams cancelP = lp(-1, -2); cancelP.setMargins(0, dp(10), 0, 0);
        cancel.setLayoutParams(cancelP); sheet.addView(cancel);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        cancel.setOnClickListener(v -> closer[0].run());
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }
    String longImgTime(long ts) {
        if (ts <= 0) return "";
        java.util.Calendar c = java.util.Calendar.getInstance(); c.setTimeInMillis(ts);
        java.util.Calendar now = java.util.Calendar.getInstance();
        java.text.SimpleDateFormat hm = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA);
        if (c.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)
                && c.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR))
            return hm.format(new java.util.Date(ts));
        java.text.SimpleDateFormat md = new java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA);
        if (c.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR))
            return md.format(new java.util.Date(ts));
        return new java.text.SimpleDateFormat("yyyy年M月d日 HH:mm", java.util.Locale.CHINA)
            .format(new java.util.Date(ts));
    }
    android.text.TextPaint longImgPaint(float size, int color, boolean bold) {
        android.text.TextPaint tp = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(size); tp.setColor(color);
        if (bold) tp.setTypeface(Typeface.DEFAULT_BOLD);
        return tp;
    }
    android.text.StaticLayout longImgLayout(String text, android.text.TextPaint tp, int maxW, float lineAdd) {
        if (text == null) text = "";
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            return android.text.StaticLayout.Builder.obtain(text, 0, text.length(), tp, Math.max(10, maxW))
                .setAlignment(android.text.Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(lineAdd, 1f).setIncludePad(false).build();
        }
        return new android.text.StaticLayout(text, tp, Math.max(10, maxW),
            android.text.Layout.Alignment.ALIGN_NORMAL, 1f, lineAdd, false);
    }
    float longImgLayoutWidth(android.text.StaticLayout sl) {
        float w = 0;
        for (int i = 0; i < sl.getLineCount(); i++) w = Math.max(w, sl.getLineWidth(i));
        return w;
    }
    // 长图里一条气泡的宽高（单位 u = 360 分之一图宽）
    float[] longImgBubbleSize(Msg m, float u) {
        if ("image".equals(m.kind) && m.media != null && !m.media.isEmpty()) {
            int[] sz = longImgMediaSize(m.media);
            float w = 190 * u;
            float h = sz[0] > 0 ? w * sz[1] / sz[0] : w;
            h = Math.max(80 * u, Math.min(240 * u, h));
            return new float[]{w, h};
        }
        if ("video".equals(m.kind) && m.media != null && !m.media.isEmpty()) {
            int[] vs = videoSize(m.media);
            float w = 210 * u;
            float h = Math.max(110 * u, Math.min(240 * u, w * vs[1] / Math.max(1, vs[0])));
            return new float[]{w, h};
        }
        if ("voice".equals(m.kind))
            return new float[]{Math.min(216, 80 + Math.max(1, m.dur) * 4) * u, 40 * u};
        if ("forward".equals(m.kind) || "merged".equals(m.kind)
                || "location".equals(m.kind) || "file".equals(m.kind)) {
            String head = "merged".equals(m.kind) ? mergedTitleOf(m.body)
                : "forward".equals(m.kind) ? stripQuoteBody(m.body).replace("[转发帖子] ", "")
                : (m.body == null ? "" : m.body);
            android.text.StaticLayout sl = longImgLayout(head,
                longImgPaint(14 * u, INK, "merged".equals(m.kind)), (int) (214 * u), 2 * u);
            float h = sl.getHeight() + 44 * u;
            if ("merged".equals(m.kind)) {
                int n = Math.min(4, mergedItems(m.body).size());
                h += n * 19 * u + (n > 0 ? 4 * u : 0);
            }
            return new float[]{238 * u, h};
        }
        String quoted = quoteOfBody(m.body);
        android.text.TextPaint tp = longImgPaint(15 * u, INK, false);
        android.text.StaticLayout sl = longImgLayout(stripQuoteBody(m.body), tp, (int) (232 * u), 2 * u);
        float w = longImgLayoutWidth(sl) + 26 * u;
        float h = sl.getHeight() + 18 * u;
        if (quoted != null) {
            android.text.StaticLayout ql = longImgLayout(quoted,
                longImgPaint(12 * u, 0xFF5A665E, false), (int) (208 * u), 1.5f * u);
            w = Math.max(w, Math.min(232 * u, longImgLayoutWidth(ql) + 16 * u) + 20 * u);
            h += Math.min(ql.getHeight(), 34 * u) + 14 * u;
        }
        return new float[]{Math.max(44 * u, w), Math.max(38 * u, h)};
    }
    void drawLongImgAvatar(Canvas cv, String name, float x, float y, float size, float u) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        String path = "";
        if (db != null && name != null && !name.isEmpty()) {
            String[] prof = db.profile(name);
            path = prof.length > 5 ? prof[5] : "";
        }
        Bitmap bm = path.isEmpty() ? null : cachedBitmap(path, (int) (size * 2));
        if (bm != null) {
            cv.save();
            Path clip = new Path();
            clip.addCircle(x + size / 2, y + size / 2, size / 2, Path.Direction.CW);
            cv.clipPath(clip);
            int side = Math.min(bm.getWidth(), bm.getHeight());
            android.graphics.Rect src = new android.graphics.Rect(
                (bm.getWidth() - side) / 2, (bm.getHeight() - side) / 2,
                (bm.getWidth() + side) / 2, (bm.getHeight() + side) / 2);
            cv.drawBitmap(bm, src, new RectF(x, y, x + size, y + size),
                new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
            cv.restore();
            return;
        }
        int[] cs = {0xFF7FB069, 0xFF6C9BC5, 0xFFF2C14E, 0xFFE08E79, 0xFF9B8EC4};
        String nm = name == null || name.isEmpty() ? "?" : name;
        p.setColor(cs[Math.abs(nm.hashCode()) % cs.length]);
        p.setStyle(Paint.Style.FILL);
        cv.drawCircle(x + size / 2, y + size / 2, size / 2, p);
        android.text.TextPaint tp = longImgPaint(size * 0.4f, 0xFFFFFFFF, true);
        tp.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = tp.getFontMetrics();
        cv.drawText(nm.substring(0, 1), x + size / 2,
            y + size / 2 - (fm.ascent + fm.descent) / 2, tp);
    }
    // 把选中的聊天记录画成一张长图（微信式：头像+绿/白气泡+时间分隔）
    Bitmap renderChatLongImage(String title, String peer, java.util.List<Msg> msgs) {
        boolean group = peer != null && isGroupPeer(peer);
        java.util.Set<String> senders = new java.util.HashSet<>();
        for (Msg m : msgs) if (!m.mine) senders.add(m.sender == null ? "" : m.sender);
        boolean showNick = group || senders.size() > 1;
        float u = 3f; // 图宽 1080
        float[] heights = new float[msgs.size()];
        float total = 0;
        for (int attempt = 0; attempt < 3; attempt++) {
            total = 68 * u + 46 * u;
            long prevTs = 0;
            for (int i = 0; i < msgs.size(); i++) {
                Msg m = msgs.get(i);
                float h = 12 * u;
                if (i == 0 || (m.ts > 0 && prevTs > 0 && m.ts - prevTs > 5 * 60 * 1000L)) h += 30 * u;
                if (m.ts > 0) prevTs = m.ts;
                float bh = longImgBubbleSize(m, u)[1] + (showNick && !m.mine ? 17 * u : 0);
                h += Math.max(36 * u, bh);
                heights[i] = h;
                total += h;
            }
            if (total <= 26000 || u <= 1.4f) break;
            u *= Math.max(0.45f, 26000f / total); // 太长就等比缩小，保证一张图存得下
        }
        int width = Math.round(360 * u);
        int height = Math.max(200, Math.round(total));
        Bitmap out;
        try { out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888); }
        catch (OutOfMemoryError e) { return null; }
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFEFF2EF); p.setStyle(Paint.Style.FILL);
        cv.drawRect(0, 0, width, height, p);
        // 头部
        p.setColor(0xFFFFFFFF); cv.drawRect(0, 0, width, 68 * u, p);
        android.text.TextPaint titleTp = longImgPaint(17 * u, INK, true);
        titleTp.setTextAlign(Paint.Align.CENTER);
        String headTitle = title == null || title.isEmpty() ? "聊天记录" : title;
        cv.drawText(android.text.TextUtils.ellipsize(headTitle, titleTp, width - 40 * u,
            android.text.TextUtils.TruncateAt.END).toString(), width / 2f, 30 * u, titleTp);
        android.text.TextPaint subTp = longImgPaint(11 * u, 0xFF9AA39B, false);
        subTp.setTextAlign(Paint.Align.CENTER);
        String range = msgs.isEmpty() ? "" : longImgTime(msgs.get(0).ts);
        cv.drawText("共 " + msgs.size() + " 条" + (range.isEmpty() ? "" : " · " + range),
            width / 2f, 52 * u, subTp);
        p.setColor(0xFFE3E8E3); cv.drawRect(0, 68 * u - 1, width, 68 * u, p);
        float y = 68 * u;
        long prevTs = 0;
        for (int i = 0; i < msgs.size(); i++) {
            Msg m = msgs.get(i);
            float rowTop = y;
            if (i == 0 || (m.ts > 0 && prevTs > 0 && m.ts - prevTs > 5 * 60 * 1000L)) {
                android.text.TextPaint timeTp = longImgPaint(11 * u, 0xFF9AA39B, false);
                timeTp.setTextAlign(Paint.Align.CENTER);
                cv.drawText(longImgTime(m.ts), width / 2f, rowTop + 20 * u, timeTp);
                rowTop += 30 * u;
            }
            if (m.ts > 0) prevTs = m.ts;
            String senderName = m.mine ? me()
                : (m.sender == null || m.sender.isEmpty() ? (peer == null ? "" : peer) : m.sender);
            float av = 36 * u;
            float avX = m.mine ? width - 14 * u - av : 14 * u;
            drawLongImgAvatar(cv, senderName, avX, rowTop + 6 * u, av, u);
            float[] bs = longImgBubbleSize(m, u);
            float bw = bs[0], bh = bs[1];
            float nickH = showNick && !m.mine ? 17 * u : 0;
            if (nickH > 0) {
                android.text.TextPaint nickTp = longImgPaint(12 * u, 0xFF9AA39B, false);
                String nick = group ? groupMemberDisplay(peer, senderName) : senderName;
                cv.drawText(android.text.TextUtils.ellipsize(nick, nickTp, 200 * u,
                    android.text.TextUtils.TruncateAt.END).toString(),
                    14 * u + av + 18 * u, rowTop + 6 * u + 12 * u, nickTp);
            }
            float bx = m.mine ? width - 14 * u - av - 10 * u - bw : 14 * u + av + 10 * u;
            float by = rowTop + 6 * u + nickH;
            boolean cardKind = "forward".equals(m.kind) || "merged".equals(m.kind)
                || "location".equals(m.kind) || "file".equals(m.kind);
            boolean mediaKind = ("image".equals(m.kind) || "video".equals(m.kind))
                && m.media != null && !m.media.isEmpty();
            if (mediaKind) {
                Bitmap bm = "video".equals(m.kind) ? videoFrame(m.media) : cachedBitmap(m.media, (int) (bw * 1.5f));
                cv.save();
                Path clip = new Path();
                clip.addRoundRect(new RectF(bx, by, bx + bw, by + bh), 10 * u, 10 * u, Path.Direction.CW);
                cv.clipPath(clip);
                p.setColor(0xFFDCE8DC); cv.drawRect(bx, by, bx + bw, by + bh, p);
                if (bm != null) {
                    float scale = Math.max(bw / bm.getWidth(), bh / bm.getHeight());
                    float dw = bm.getWidth() * scale, dh = bm.getHeight() * scale;
                    cv.drawBitmap(bm, null,
                        new RectF(bx + (bw - dw) / 2, by + (bh - dh) / 2, bx + (bw + dw) / 2, by + (bh + dh) / 2),
                        new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
                }
                cv.restore();
                if ("video".equals(m.kind)) {
                    p.setColor(0x66000000);
                    cv.drawCircle(bx + bw / 2, by + bh / 2, 22 * u, p);
                    p.setColor(0xFFFFFFFF);
                    Path tri = new Path();
                    tri.moveTo(bx + bw / 2 - 7 * u, by + bh / 2 - 10 * u);
                    tri.lineTo(bx + bw / 2 - 7 * u, by + bh / 2 + 10 * u);
                    tri.lineTo(bx + bw / 2 + 10 * u, by + bh / 2);
                    tri.close(); cv.drawPath(tri, p);
                }
            } else {
                // 气泡底 + 朝头像的小尾巴
                p.setColor(cardKind ? 0xFFFFFFFF : m.mine ? 0xFF95EC69 : 0xFFFFFFFF);
                Path bubblePath = new Path();
                bubblePath.addRoundRect(new RectF(bx, by, bx + bw, by + bh), 8 * u, 8 * u, Path.Direction.CW);
                float ty = by + 16 * u;
                if (m.mine) {
                    bubblePath.moveTo(bx + bw - 1, ty - 5 * u);
                    bubblePath.lineTo(bx + bw + 6 * u, ty);
                    bubblePath.lineTo(bx + bw - 1, ty + 5 * u);
                } else {
                    bubblePath.moveTo(bx + 1, ty - 5 * u);
                    bubblePath.lineTo(bx - 6 * u, ty);
                    bubblePath.lineTo(bx + 1, ty + 5 * u);
                }
                bubblePath.close();
                cv.drawPath(bubblePath, p);
                if (!m.mine || cardKind) {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1f, 0.7f * u));
                    p.setColor(0xFFD9D9D9);
                    cv.drawRoundRect(new RectF(bx, by, bx + bw, by + bh), 8 * u, 8 * u, p);
                    p.setStyle(Paint.Style.FILL);
                }
                if ("voice".equals(m.kind)) {
                    android.text.TextPaint durTp = longImgPaint(15 * u, 0xFF262626, false);
                    String dur = Math.max(1, m.dur) + "\"";
                    float cx = m.mine ? bx + bw - 26 * u : bx + 26 * u;
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.9f * u); p.setColor(0xFF262626);
                    p.setStrokeCap(Paint.Cap.ROUND);
                    float[] radii = {4 * u, 7.5f * u, 11 * u};
                    for (float r : radii) {
                        RectF oval = new RectF(cx - r, by + bh / 2 - r, cx + r, by + bh / 2 + r);
                        if (m.mine) cv.drawArc(oval, -52f, 104f, false, p);
                        else cv.drawArc(oval, 128f, 104f, false, p);
                    }
                    p.setStyle(Paint.Style.FILL);
                    if (m.mine) cv.drawText(dur, bx + 13 * u, by + bh / 2 + 5.5f * u, durTp);
                    else cv.drawText(dur, bx + bw - 13 * u - durTp.measureText(dur),
                        by + bh / 2 + 5.5f * u, durTp);
                } else if (cardKind) {
                    String head = "merged".equals(m.kind) ? mergedTitleOf(m.body)
                        : "forward".equals(m.kind) ? stripQuoteBody(m.body).replace("[转发帖子] ", "")
                        : (m.body == null ? "" : m.body);
                    android.text.StaticLayout sl = longImgLayout(head,
                        longImgPaint(14 * u, INK, "merged".equals(m.kind)), (int) (214 * u), 2 * u);
                    cv.save(); cv.translate(bx + 12 * u, by + 10 * u); sl.draw(cv); cv.restore();
                    float cy = by + 10 * u + sl.getHeight();
                    if ("merged".equals(m.kind)) {
                        android.text.TextPaint pvTp = longImgPaint(12 * u, 0xFF888888, false);
                        java.util.List<Msg> items = mergedItems(m.body);
                        for (int k = 0; k < Math.min(4, items.size()); k++) {
                            cy += 19 * u;
                            String line = items.get(k).sender + "：" + msgText(items.get(k));
                            cv.drawText(android.text.TextUtils.ellipsize(line, pvTp, 214 * u,
                                android.text.TextUtils.TruncateAt.END).toString(), bx + 12 * u, cy, pvTp);
                        }
                    }
                    p.setColor(0xFFEDEDED);
                    cv.drawRect(bx, by + bh - 26 * u, bx + bw, by + bh - 26 * u + Math.max(1f, 0.6f * u), p);
                    android.text.TextPaint footTp = longImgPaint(11 * u, 0xFF999999, false);
                    String foot = "merged".equals(m.kind) ? "聊天记录"
                        : "forward".equals(m.kind) ? "校园论坛帖子"
                        : "location".equals(m.kind) ? "位置" : "文件";
                    cv.drawText(foot, bx + 12 * u, by + bh - 9 * u, footTp);
                } else {
                    String quoted = quoteOfBody(m.body);
                    float textY = by + 9 * u;
                    if (quoted != null) {
                        android.text.StaticLayout ql = longImgLayout(quoted,
                            longImgPaint(12 * u, 0xFF5A665E, false), (int) (208 * u), 1.5f * u);
                        float qh = Math.min(ql.getHeight(), 34 * u);
                        p.setColor(m.mine ? 0xFF7ED957 : 0xFFF0F3F0);
                        cv.drawRoundRect(new RectF(bx + 10 * u, textY, bx + bw - 10 * u, textY + qh + 10 * u),
                            6 * u, 6 * u, p);
                        cv.save();
                        cv.clipRect(bx + 10 * u, textY, bx + bw - 10 * u, textY + qh + 10 * u);
                        cv.translate(bx + 18 * u, textY + 5 * u); ql.draw(cv); cv.restore();
                        textY += qh + 16 * u;
                    }
                    android.text.StaticLayout sl = longImgLayout(stripQuoteBody(m.body),
                        longImgPaint(15 * u, INK, false), (int) (232 * u), 2 * u);
                    cv.save(); cv.translate(bx + 13 * u, textY); sl.draw(cv); cv.restore();
                }
            }
            y += heights[i];
        }
        android.text.TextPaint footTp = longImgPaint(11 * u, 0xFF9AA39B, false);
        footTp.setTextAlign(Paint.Align.CENTER);
        cv.drawText("校园论坛 · 聊天记录", width / 2f, height - 20 * u, footTp);
        return out;
    }
    boolean saveBitmapToGallery(Bitmap bm, String label) {
        if (bm == null) return false;
        String name = "campus-forum-" + label + "-"
            + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.CHINA)
                .format(new java.util.Date()) + ".jpg";
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/校园论坛");
                v.put(android.provider.MediaStore.Images.Media.IS_PENDING, 1);
                android.net.Uri uri = getContentResolver().insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return false;
                java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                if (os == null) return false;
                boolean ok = bm.compress(Bitmap.CompressFormat.JPEG, 92, os);
                os.close();
                v.clear();
                v.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(uri, v, null, null);
                return ok;
            }
            java.io.File dir = getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES);
            if (dir == null) return false;
            java.io.File sub = new java.io.File(dir, "校园论坛");
            if (!sub.exists()) sub.mkdirs();
            java.io.File f = new java.io.File(sub, name);
            java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
            boolean ok = bm.compress(Bitmap.CompressFormat.JPEG, 92, fos);
            fos.close();
            android.media.MediaScannerConnection.scanFile(this,
                new String[]{f.getAbsolutePath()}, new String[]{"image/jpeg"}, null);
            return ok;
        } catch (Exception e) { return false; }
    }
    // 多选底下点「生成长图」：画成长图、保存到手机相册，并弹出预览确认
    void generateLongImage(String peer, java.util.List<Msg> picked) {
        if (picked.isEmpty()) { toast("先选一条消息"); return; }
        toast("正在生成长图…");
        final String title = isGroupPeer(peer) ? displayName(peer) + "的群聊记录"
            : me() + "和" + displayName(peer) + "的聊天记录";
        new Thread(() -> {
            Bitmap bm = renderChatLongImage(title, peer, picked);
            boolean ok = bm != null && saveBitmapToGallery(bm, "长图");
            runOnUiThread(() -> {
                if (bm == null) { toast("长图生成失败，少选几条试试"); return; }
                toast(ok ? "长图已保存到手机相册" : "长图生成好了，但保存失败");
                LinearLayout page = col(); page.setBackgroundColor(0xFF111111);
                FrameLayout bar = new FrameLayout(this); bar.setBackgroundColor(0xFF111111);
                bar.setPadding(dp(6), dp(6), dp(10), dp(6));
                TextView close = tv("关闭", 16, 0xFFFFFFFF, false);
                close.setGravity(Gravity.CENTER);
                close.setOnClickListener(v -> popOverlay());
                bar.addView(close, new FrameLayout.LayoutParams(dp(56), dp(38),
                    Gravity.LEFT | Gravity.CENTER_VERTICAL));
                TextView t = tv("生成长图", 16, 0xFFFFFFFF, true); t.setGravity(Gravity.CENTER);
                FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
                tp.setMargins(dp(64), 0, dp(64), 0); t.setLayoutParams(tp); bar.addView(t);
                page.addView(bar);
                ImageView iv = new ImageView(this);
                iv.setAdjustViewBounds(true); iv.setScaleType(ImageView.ScaleType.FIT_XY);
                iv.setImageBitmap(bm);
                iv.setLayoutParams(lp(-1, -2));
                ScrollView sv = scroll(iv); sv.setLayoutParams(lp(-1, 0));
                ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
                page.addView(sv);
                TextView tip = tv(ok ? "已保存到手机相册（Pictures/校园论坛）" : "保存失败，请重试",
                    13, 0xFFCCCCCC, false);
                tip.setGravity(Gravity.CENTER); tip.setPadding(dp(16), dp(12), dp(16), dp(16));
                page.addView(tip);
                pushOverlay(page);
            });
        }).start();
    }

    // actions: [引用, 删除, 选择, 多选, 撤回]，复制/转发在菜单内直接处理
    void showChatMsgMenu(String peer, Msg m, View anchor, Runnable[] actions) {
        java.util.List<String[]> items = new ArrayList<>();
        if ("voice".equals(m.kind)) {
            // 语音长按（v70 测试补充）：转发/引用/删除/撤回/多选，不要语音转文字
            items.add(new String[]{"sendplane", "转发"});
            items.add(new String[]{"quote", "引用"});
            items.add(new String[]{"trash", "删除"});
            if (m.mine) items.add(new String[]{"recall", "撤回"});
            items.add(new String[]{"multi", "多选"});
        } else {
            // 只有文本消息能复制/选择；照片/视频/通话/位置/文件/转发帖子没有这两项
            boolean isText = m.kind == null || m.kind.isEmpty() || "text".equals(m.kind);
            if (isText) items.add(new String[]{"copy", "复制"});
            items.add(new String[]{"sendplane", "转发"});
            items.add(new String[]{"quote", "引用"});
            items.add(new String[]{"trash", "删除"});
            if (isText) items.add(new String[]{"selecttext", "选择"});
            items.add(new String[]{"multi", "多选"});
            if (m.mine) items.add(new String[]{"recall", "撤回"});
        }
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x00000000); // 长按画面不变暗（v70）
        // 长按黑色框做小、不横跨整屏（v70）：每格收窄，7 项约 302dp 居中于气泡
        int itemW = items.size() <= 2 ? dp(56) : items.size() >= 7 ? dp(42) : dp(46);
        int menuW = itemW * items.size() + dp(8);
        int menuH = dp(64);
        LinearLayout menu = row();
        menu.setBackground(round(0xFF2B2B2B, 16));
        menu.setElevation(dp(8));
        menu.setPadding(dp(4), dp(6), dp(4), dp(6));
        final Runnable[] closer = new Runnable[1];
        final boolean[] closing = {false};
        for (String[] item : items) {
            final String label = item[1];
            LinearLayout cell = col(); cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setLayoutParams(lp(itemW, -2));
            cell.setPadding(0, dp(2), 0, dp(2));
            IconView iv = new IconView(this, item[0], 0xFFFFFFFF);
            iv.setLayoutParams(lp(dp(22), dp(22)));
            cell.addView(iv);
            TextView lab = tv(label, 11, 0xFFFFFFFF, false);
            lab.setGravity(Gravity.CENTER); lab.setPadding(0, dp(4), 0, 0);
            cell.addView(lab);
            cell.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) v.setBackground(round(0xFF454545, 12));
                else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) v.setBackground(null);
                return false;
            });
            cell.setOnClickListener(v -> {
                if (closer[0] != null) closer[0].run();
                new android.os.Handler().postDelayed(() -> {
                    if (label.equals("复制")) copyChatText(msgText(m));
                    else if (label.equals("转发")) showMsgForwardPicker(java.util.Collections.singletonList(m), null);
                    else if (label.equals("引用") && actions[0] != null) actions[0].run();
                    else if (label.equals("删除") && actions[1] != null) actions[1].run();
                    else if (label.equals("选择") && actions[2] != null) actions[2].run();
                    else if (label.equals("多选") && actions[3] != null) actions[3].run();
                    else if (label.equals("撤回") && actions[4] != null) actions[4].run();
                }, 190);
            });
            menu.addView(cell);
        }
        // 定位：黑框在气泡上方，小三角尖贴气泡上边一点点；上方放不下才到下方。
        // v87 根源：dim 是 root 的子View、落在 root padding（状态栏让位）内侧，
        // 菜单 margin 以 dim 左上为原点；旧版只减 root 屏幕坐标、没减 root
        // paddingTop，整框被状态栏高度往下推，正好压住被长按的气泡（测试截图）。
        int[] aLoc = new int[2]; anchor.getLocationOnScreen(aLoc);
        int[] rLoc = new int[2]; root.getLocationOnScreen(rLoc);
        int anchorCx = aLoc[0] - rLoc[0] - root.getPaddingLeft() + anchor.getWidth() / 2;
        int anchorTop = aLoc[1] - rLoc[1] - root.getPaddingTop();
        int anchorBottom = anchorTop + anchor.getHeight();
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = root.getHeight() > 0
            ? root.getHeight() - root.getPaddingTop() - root.getPaddingBottom()
            : getResources().getDisplayMetrics().heightPixels;
        boolean above = anchorTop > menuH + dp(24);
        int menuX = Math.max(dp(8), Math.min(anchorCx - menuW / 2, screenW - menuW - dp(8)));
        int menuY = above ? anchorTop - menuH - dp(10) : Math.min(anchorBottom + dp(10), screenH - menuH - dp(12));
        final int triCx = Math.max(dp(18), Math.min(anchorCx - menuX, menuW - dp(18)));
        View tri = new View(this) {
            @Override protected void onDraw(Canvas cv) {
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setColor(0xFF2B2B2B); paint.setStyle(Paint.Style.FILL);
                Path triP = new Path();
                if (above) {
                    triP.moveTo(triCx - dp(8), 0); triP.lineTo(triCx + dp(8), 0); triP.lineTo(triCx, dp(9));
                } else {
                    triP.moveTo(triCx - dp(8), dp(9)); triP.lineTo(triCx + dp(8), dp(9)); triP.lineTo(triCx, 0);
                }
                triP.close(); cv.drawPath(triP, paint);
            }
        };
        FrameLayout.LayoutParams menuP = new FrameLayout.LayoutParams(menuW, menuH);
        menuP.setMargins(menuX, menuY, 0, 0);
        dim.addView(menu, menuP);
        FrameLayout.LayoutParams triP = new FrameLayout.LayoutParams(menuW, dp(9));
        triP.setMargins(menuX, above ? menuY + menuH - dp(1) : menuY - dp(8), 0, 0);
        dim.addView(tri, triP);
        closer[0] = () -> {
            if (closing[0]) return; closing[0] = true;
            if (activeSheetClose == closer[0]) activeSheetClose = null;
            dim.animate().alpha(0f).setDuration(140).start();
            menu.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(140)
                .withEndAction(() -> { overlays.remove(dim); root.removeView(dim); updateAuditFab(); }).start();
            tri.animate().alpha(0f).setDuration(140).start();
        };
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        menu.setOnClickListener(v -> {});
        pushOverlay(dim);
        dim.setAlpha(0f); menu.setAlpha(0f); tri.setAlpha(0f);
        menu.setScaleX(0.9f); menu.setScaleY(0.9f);
        menu.setPivotX(triCx); menu.setPivotY(above ? menuH : 0);
        dim.animate().alpha(1f).setDuration(150).start();
        tri.animate().alpha(1f).setDuration(150).start();
        menu.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(210)
            .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
    }

    void showChat(String peer) {
        prefs.edit().remove(acctKey("unread_chat_", peer)).remove(acctKey("unread_count_", peer)).apply();
        buildNav(); // 未读角标数字同步减少
        invalidateTabs(3); // 回消息列表时刷新最后一条/排序，滚动位置恢复
        LinearLayout page = col();
        int chatBg = prefs.getInt(acctKey("chatbg_", peer), 0xFFEFF2EF);
        page.setBackgroundColor(chatBg);
        // 顶栏：左返回、好友名字顶部居中（点进主页）、右上角三个点（聊天信息）
        FrameLayout bar = new FrameLayout(this); bar.setBackgroundColor(BG);
        bar.setPadding(dp(6), dp(6), dp(10), dp(6));
        final boolean multiTop = peer.equals(multiChatPeer);
        if (multiTop) {
            // 微信多选：顶栏左「取消」、中间已选条数，底下转发/生成长图/删除
            TextView multiCancelTop = tv("取消", 16, INK, false);
            multiCancelTop.setGravity(Gravity.CENTER);
            multiCancelTop.setOnClickListener(v -> {
                multiChatPeer = null; multiSelected.clear(); multiChatPage = null;
                chatRefreshNoSlide = true;
                popOverlay(); showChat(peer);
            });
            bar.addView(multiCancelTop, new FrameLayout.LayoutParams(dp(56), dp(38), Gravity.LEFT | Gravity.CENTER_VERTICAL));
        } else {
            FrameLayout chatBack = backBtn();
            chatBack.setOnClickListener(v -> popOverlay());
            bar.addView(chatBack, new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.LEFT | Gravity.CENTER_VERTICAL));
        }
        TextView peerName = tv(multiTop ? "已选 " + multiSelected.size() + " 条"
            : isGroupPeer(peer) ? displayName(peer) + "(" + db.groupMemberCount(groupCodeOf(peer)) + ")"
            : displayName(peer), 17, INK, true); // 微信群聊标题：群名(人数)
        peerName.setGravity(Gravity.CENTER);
        peerName.setSingleLine(true); peerName.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams pnP = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        pnP.setMargins(dp(48), 0, dp(48), 0); peerName.setLayoutParams(pnP);
        if (!multiTop) peerName.setOnClickListener(v -> { if (isGroupPeer(peer)) showGroupInfo(peer); else showProfile(peer); });
        bar.addView(peerName);
        FrameLayout dotsBox = new FrameLayout(this);
        if (multiTop) dotsBox.setVisibility(View.INVISIBLE);
        IconView dots = new IconView(this, "dots", INK);
        dotsBox.addView(dots, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        dotsBox.setOnClickListener(v -> { if (isGroupPeer(peer)) showGroupInfo(peer); else showChatInfo(peer); });
        bar.addView(dotsBox, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.RIGHT | Gravity.CENTER_VERTICAL));
        page.addView(bar);
        LinearLayout body = col(); body.setPadding(dp(14), dp(14), dp(14), dp(14));
        final boolean multiMode = peer.equals(multiChatPeer);
        if (multiMode) multiChatPage = page;
        final java.util.List<Object[]> bubbleInfos = new ArrayList<>(); // {Msg, bubble, line}
        final java.util.Map<Long, FrameLayout> multiChecks = new java.util.HashMap<>();
        for (Msg m : db.messages(me(), peer)) {
            if ("system".equals(m.kind)) {
                TextView st = tv(m.body == null ? "" : m.body, 12, 0xFF9AA39B, false);
                st.setGravity(Gravity.CENTER);
                st.setPadding(dp(10), dp(7), dp(10), dp(7));
                body.addView(st);
                continue;
            }
            if ("recall".equals(m.kind)) {
                String recallWho = isGroupPeer(peer) ? groupMemberDisplay(peer, m.sender) : displayName(peer);
                TextView rt = tv(m.mine ? "你撤回了一条消息" : recallWho + "撤回了一条消息", 12, 0xFF9AA39B, false);
                rt.setGravity(Gravity.CENTER);
                rt.setPadding(0, dp(7), 0, dp(7));
                body.addView(rt);
                continue;
            }
            LinearLayout line = row(); line.setGravity(m.mine ? Gravity.END : Gravity.START);
            line.setPadding(0, dp(5), 0, dp(5));
            if (multiMode) {
                FrameLayout check = new FrameLayout(this);
                boolean sel0 = multiSelected.contains(m.id);
                GradientDrawable ring = new GradientDrawable(); ring.setShape(GradientDrawable.OVAL);
                ring.setColor(sel0 ? 0xFF07C160 : 0x00000000);
                ring.setStroke(Math.max(1, dp(1)), sel0 ? 0xFF07C160 : 0xFFB9C4B9);
                check.setBackground(ring);
                IconView tick = new IconView(this, "check", 0xFFFFFFFF);
                tick.setVisibility(sel0 ? View.VISIBLE : View.INVISIBLE);
                check.addView(tick, new FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER));
                LinearLayout.LayoutParams checkP = lp(dp(24), dp(24)); checkP.setMargins(0, 0, dp(6), 0);
                check.setLayoutParams(checkP);
                multiChecks.put(m.id, check);
                line.addView(check);
            }
            final String senderName = m.sender == null || m.sender.isEmpty() ? peer : m.sender;
            if (!m.mine) {
                View av = avatar(senderName, 34);
                av.setOnClickListener(v -> showProfile(senderName));
                line.addView(av);
            }
            View bubble;
            if ("image".equals(m.kind) && m.media != null && !m.media.isEmpty()) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                try { Bitmap bm = BitmapFactory.decodeFile(m.media); if (bm != null) iv.setImageBitmap(bm); } catch (Exception ignored) {}
                iv.setBackground(roundStroke(CARD, 0xFFD6D6D6, 14));
                iv.setElevation(dp(1)); iv.setClipToOutline(true);
                iv.setOutlineProvider(new ViewOutlineProvider() {
                    public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(14)); }
                });
                iv.setLayoutParams(lp(dp(170), dp(170)));
                iv.setOnClickListener(v -> {
                    LinearLayout full = col(); full.setBackgroundColor(0xFF000000); full.setGravity(Gravity.CENTER);
                    ImageView big = new ImageView(this);
                    big.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    try { Bitmap bm = BitmapFactory.decodeFile(m.media); if (bm != null) big.setImageBitmap(bm); } catch (Exception ignored) {}
                    big.setLayoutParams(lp(-1, -1));
                    full.addView(big);
                    full.setOnClickListener(x -> popOverlay());
                    pushOverlay(full);
                });
                bubble = iv;
            } else if ("video".equals(m.kind) && m.media != null && !m.media.isEmpty()) {
                int[] vs = videoSize(m.media);
                int vw = dp(210);
                int vh = Math.max(dp(120), Math.min(dp(320), (int) ((long) vw * vs[1] / Math.max(1, vs[0]))));
                FrameLayout cov = videoCover(m.media, 14);
                cov.setElevation(dp(1));
                cov.setLayoutParams(lp(vw, vh));
                cov.setOnClickListener(v -> playVideoInline(cov, m.media));
                bubble = cov;
            } else if ("voice".equals(m.kind) && m.media != null && !m.media.isEmpty()) {
                // v74 私信语音按微信：绿/白气泡+朝头像小尾巴、无描边投影；
                // 自己秒数在左、声波弧在右（朝头像），对方声波弧在左、秒数在右；
                // 声波是无圈三道弧（旧版圆圈声波是底栏图标的样子，不是微信语音气泡）。
                // 宽度随秒数变长（微信式）：1秒约84dp起、每秒约+4dp、封顶约216dp。
                LinearLayout vb = row();
                vb.setPadding(m.mine ? dp(12) : dp(18), dp(9), m.mine ? dp(18) : dp(12), dp(9));
                vb.setBackground(wxVoiceBubbleBg(m.mine));
                vb.setElevation(0);
                IconView wave = new IconView(this, m.mine ? "wxvoiceR" : "wxvoiceL", 0xFF262626);
                wave.setLayoutParams(lp(dp(20), dp(20)));
                TextView dur = tv(Math.max(1, m.dur) + "\"", 15, 0xFF262626, false);
                if (m.mine) { dur.setPadding(0, 0, dp(7), 0); vb.addView(dur); vb.addView(wave); }
                else { dur.setPadding(dp(7), 0, 0, 0); vb.addView(wave); vb.addView(dur); }
                int voiceW = Math.min(216, 80 + Math.max(1, m.dur) * 4);
                vb.setLayoutParams(lp(dp(voiceW), dp(40)));
                bindVoiceBubble(vb, m.media, wave);
                // 气泡任意区域都能点播（子控件长按监听会吃触摸，只挂容器点秒数/声波没反应）；
                // 按下整泡变深（微信式 pressed），不缩放；触摸不消费，长按菜单/滚动照常。
                final String voicePathF = m.media;
                setClickRecursive(vb, v -> playVoice(voicePathF, wave, vb));
                setTouchRecursive(vb, (v, e) -> {
                    int a = e.getActionMasked();
                    if (a == MotionEvent.ACTION_DOWN) vb.setPressed(true);
                    else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) vb.setPressed(false);
                    return false;
                });
                bubble = vb;
            } else if ("call".equals(m.kind)) {
                // 微信式通话小气泡：已取消 + 电话/视频图标，不要大卡片
                boolean isVideoCall = "video".equals(m.media) || (m.body != null && m.body.contains("视频"));
                LinearLayout cb = row();
                cb.setPadding(dp(13), dp(9), dp(13), dp(9));
                cb.setBackground(chatBubbleBg(m.mine, 8));
                cb.setElevation(dp(1));
                TextView ct = tv("已取消", 15, INK, false);
                cb.addView(ct);
                IconView cic = new IconView(this, isVideoCall ? "video" : "phone", 0xFF262626);
                LinearLayout.LayoutParams cicP = lp(dp(22), dp(22)); cicP.setMargins(dp(9), 0, 0, 0);
                cic.setLayoutParams(cicP);
                if (!isVideoCall) cic.setRotation(135f);
                cb.addView(cic);
                // v71 点「已取消」气泡重新拨打：视频图标重拨视频、电话图标重拨语音。
                // 根源：长按菜单把 OnLongClickListener 递归挂到气泡内的文字/图标上，
                // 子控件因此吃掉触摸，点在文字/图标上根本触发不了气泡容器的点击，
                // 只有点到边缘空白才有反应，看起来像没反应/延迟。
                // 修法：点击同样递归挂到每个子控件（气泡任意区域都能点），
                // 按下同帧轻缩反馈（触摸监听只做反馈不消费事件，长按菜单/滚动不受影响），
                // 抬手立刻进通话页，无 postDelayed、无等待。
                cb.setContentDescription(isVideoCall ? "重新拨打视频电话" : "重新拨打语音电话");
                View.OnClickListener redial = v -> showCallDemo(peer, isVideoCall);
                setClickRecursive(cb, redial);
                setTouchRecursive(cb, (v, e) -> {
                    if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                        cb.animate().cancel();
                        cb.setScaleX(0.96f); cb.setScaleY(0.96f);
                    } else if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP
                            || e.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL) {
                        cb.animate().scaleX(1f).scaleY(1f).setDuration(160)
                            .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
                    }
                    return false;
                });
                bubble = cb;
            } else if ("merged".equals(m.kind)) {
                bubble = mergedBubble(m);
            } else if ("forward".equals(m.kind) || (m.body != null && m.body.startsWith("[转发帖子] "))) {
                bubble = forwardBubble(m);
            } else if ("location".equals(m.kind) || "file".equals(m.kind)) {
                LinearLayout cardB = row();
                cardB.setPadding(dp(12), dp(11), dp(12), dp(11));
                cardB.setBackground(chatBubbleBg(m.mine, 8));
                cardB.setElevation(dp(1));
                FrameLayout iconBox = new FrameLayout(this);
                iconBox.setBackground(round("location".equals(m.kind) ? 0xFFE8F5E9 : 0xFFF0F3F0, 12));
String iconType = "location".equals(m.kind) ? "pin" : "file";
                IconView bic = new IconView(this, iconType, 0xFF2F7D4F);
                iconBox.addView(bic, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
                iconBox.setLayoutParams(lp(dp(44), dp(44)));
                cardB.addView(iconBox);
                LinearLayout texts = col(); texts.setPadding(dp(11), 0, 0, 0);
                TextView bt1 = tv(m.body == null ? "" : m.body, 15, INK, "location".equals(m.kind));
                bt1.setSingleLine(true); bt1.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(bt1);
String subText = "location".equals(m.kind) ? "位置" : "文件 · 已保存在本机";
                TextView bt2 = tv(subText, 12, 0xFF5A665E, false);
                bt2.setPadding(0, dp(3), 0, 0); texts.addView(bt2);
                LinearLayout.LayoutParams textsP = lp(0, -2); textsP.weight = 1; texts.setLayoutParams(textsP);
                cardB.addView(texts);
                cardB.setLayoutParams(lp(dp(238), -2));
                final String kindF = m.kind;
cardB.setOnClickListener(v -> toast("location".equals(kindF) ? "位置：" + m.body : "文件已保存在本机"));
                bubble = cardB;
            } else {
                String quoted = quoteOfBody(m.body);
                TextView tb = tv(stripQuoteBody(m.body), 15, INK, false);
                tb.setLineSpacing(dp(2), 1f);
                tb.setMaxWidth(dp(260));
                if (quoted == null) {
                    tb.setPadding(dp(13), dp(9), dp(13), dp(9));
                    tb.setBackground(chatBubbleBg(m.mine, 8));
                    tb.setElevation(dp(1));
                    bubble = tb;
                } else {
                    LinearLayout qb = col();
                    qb.setPadding(dp(10), dp(8), dp(10), dp(8));
                    qb.setBackground(chatBubbleBg(m.mine, 8));
                    qb.setElevation(dp(1));
                    TextView qt = tv(quoted, 12, 0xFF5A665E, false);
                    qt.setBackground(round(m.mine ? 0xFF7ED957 : 0xFFF0F3F0, 6));
                    qt.setPadding(dp(8), dp(5), dp(8), dp(5));
                    qt.setMaxLines(2); qt.setEllipsize(TextUtils.TruncateAt.END);
                    qt.setMaxWidth(dp(240));
                    qb.addView(qt);
                    tb.setPadding(dp(3), dp(6), dp(3), dp(1));
                    qb.addView(tb);
                    qb.setTag(tb); // 选择文字时选正文
                    bubble = qb;
                }
            }
            LinearLayout.LayoutParams bp = (LinearLayout.LayoutParams) bubble.getLayoutParams();
            if (bp == null) bp = lp(-2, -2);
            bp.setMargins(dp(8), 0, dp(8), 0); bubble.setLayoutParams(bp);
            if (multiMode && m.mine) {
                View spacer = new View(this);
                LinearLayout.LayoutParams spacerP = lp(0, 1); spacerP.weight = 1;
                spacer.setLayoutParams(spacerP);
                line.addView(spacer);
            }
            // 微信群聊：对方气泡上方显示群昵称（可在群信息里关掉）
            boolean showGroupNick = isGroupPeer(peer) && !m.mine
                && prefs.getBoolean(acctKey("group_show_nick_", peer), true);
            if (showGroupNick) {
                LinearLayout wrap = col();
                TextView nickTv = tv(groupMemberDisplay(peer, senderName), 12, 0xFF9AA39B, false);
                nickTv.setSingleLine(true); nickTv.setEllipsize(TextUtils.TruncateAt.END);
                nickTv.setPadding(dp(10), 0, dp(8), dp(3));
                wrap.addView(nickTv);
                wrap.addView(bubble);
                line.addView(wrap);
            } else {
                line.addView(bubble);
            }
            if (m.mine) {
                View av = avatar(me(), 34);
                av.setOnClickListener(v -> showProfile(me()));
                line.addView(av);
            }
            bubbleInfos.add(new Object[]{m, bubble, line});
            body.addView(line);
        }
        ScrollView sv = scroll(body); sv.setLayoutParams(lp(-1, 0)); ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        page.addView(sv);
        if (chatRestoreScrollY >= 0) {
            final int restoreY = chatRestoreScrollY; chatRestoreScrollY = -1;
            sv.post(() -> sv.scrollTo(0, restoreY));
        } else sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
        // 微信式气泡出现：刚发出的最后一条从下方淡入上移
        if (peer.equals(pendingChatAnimPeer)) {
            pendingChatAnimPeer = null;
            if (body.getChildCount() > 0) {
                View last = body.getChildAt(body.getChildCount() - 1);
                last.setAlpha(0f); last.setTranslationY(dp(18));
                last.animate().alpha(1f).translationY(0).setDuration(260)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
            }
        }
        // 引用条（长按引用后出现，发送时带上引用，点叉取消）
        final String[] pendingQuote = {null};
        LinearLayout quoteBar = row(); quoteBar.setBackgroundColor(0xFFF7F7F7);
        quoteBar.setPadding(dp(14), dp(8), dp(8), dp(2));
        TextView quoteTv = tv("", 13, 0xFF5A665E, false);
        quoteTv.setSingleLine(true); quoteTv.setEllipsize(TextUtils.TruncateAt.END);
        quoteTv.setBackground(round(0xFFE9EFE9, 6));
        quoteTv.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams quoteTvP = lp(0, -2); quoteTvP.weight = 1; quoteTv.setLayoutParams(quoteTvP);
        quoteBar.addView(quoteTv);
        TextView quoteX = tv("✕", 15, SUB, false);
        quoteX.setGravity(Gravity.CENTER); quoteX.setLayoutParams(lp(dp(36), dp(36)));
        quoteX.setOnClickListener(v -> { pendingQuote[0] = null; quoteBar.setVisibility(View.GONE); });
        quoteBar.addView(quoteX);
        quoteBar.setVisibility(View.GONE);
        quoteBar.setLayoutParams(lp(-1, -2));
        page.addView(quoteBar);
        // 选择文字条（长按选择后出现：原气泡里选字，底部取消/复制选中）
        LinearLayout selectBar = row(); selectBar.setBackgroundColor(0xFFFFFFFF);
        selectBar.setPadding(dp(14), dp(8), dp(10), dp(8));
        selectBar.setElevation(dp(2));
        TextView selectPreview = tv("", 14, INK, false);
        selectPreview.setMaxLines(2); selectPreview.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams selectPreviewP = lp(0, -2); selectPreviewP.weight = 1;
        selectPreview.setLayoutParams(selectPreviewP);
        selectBar.addView(selectPreview);
        TextView selectCancel = tv("取消", 15, 0xFF576B95, false);
        selectCancel.setPadding(dp(12), dp(8), dp(6), dp(8));
        selectBar.addView(selectCancel);
        TextView selectCopy = tv("复制选中", 15, 0xFFFFFFFF, true);
        selectCopy.setGravity(Gravity.CENTER);
        selectCopy.setBackground(round(0xFF07C160, 8));
        selectCopy.setPadding(dp(14), dp(8), dp(14), dp(8));
        selectBar.addView(selectCopy);
        selectBar.setVisibility(View.GONE);
        selectBar.setLayoutParams(lp(-1, -2));
        page.addView(selectBar);
        final TextView[] selectingTv = {null};
        Runnable exitSelect = () -> {
            if (selectingTv[0] != null) {
                selectingTv[0].setTextIsSelectable(false);
                selectingTv[0].clearFocus();
                selectingTv[0] = null;
            }
            selectPreview.setTextIsSelectable(false);
            selectBar.setVisibility(View.GONE);
        };
        selectCancel.setOnClickListener(v -> exitSelect.run());
        selectCopy.setOnClickListener(v -> {
            TextView src = selectingTv[0] != null ? selectingTv[0] : selectPreview;
            CharSequence text = src.getText();
            int a = Math.max(0, src.getSelectionStart()), b = Math.max(0, src.getSelectionEnd());
            String picked = (text != null && b > a && b <= text.length()) ? text.subSequence(a, b).toString()
                : (text == null ? "" : text.toString());
            exitSelect.run();
            if (!picked.isEmpty()) copyChatText(picked);
        });
        // 底部栏（微信式）：左声波圆圈切换语音/打字 / 白色输入框 / 表情 / 加号（有字时变发送）
        View bottomDiv = new View(this); bottomDiv.setBackgroundColor(0xFFDDDDDD);
        bottomDiv.setLayoutParams(lp(-1, Math.max(1, dp(1) / 2)));
        page.addView(bottomDiv);
        FrameLayout bottomWrap = new FrameLayout(this);
        LinearLayout bottom = row(); bottom.setBackgroundColor(0xFFF7F7F7); bottom.setPadding(dp(8), dp(7), dp(8), dp(10));
        final boolean[] voiceMode = {false};
        final BoolCallback[] applyVoiceModeRef = new BoolCallback[1];
        FrameLayout voiceBox = new FrameLayout(this);
        IconView voiceIcon = new IconView(this, "voicewave", 0xFF262626);
        voiceBox.addView(voiceIcon, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        IconView keyboardIcon = new IconView(this, "keyboard", 0xFF262626);
        keyboardIcon.setVisibility(View.GONE);
        voiceBox.addView(keyboardIcon, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        LinearLayout.LayoutParams voiceBoxP = lp(dp(40), dp(40)); voiceBoxP.setMargins(0, 0, dp(4), 0);
        voiceBox.setLayoutParams(voiceBoxP);
        voiceBox.setContentDescription("切换语音输入");
        voiceBox.setOnClickListener(v -> { if (applyVoiceModeRef[0] != null) applyVoiceModeRef[0].onChange(!voiceMode[0]); });
        bottom.addView(voiceBox);
        EditText say = input("发消息", false);
        say.setBackground(roundStroke(0xFFFFFFFF, 0xFFD9D9D9, 6));
        say.setPadding(dp(12), dp(8), dp(12), dp(8));
        say.setMinHeight(dp(40));
        say.setOnFocusChangeListener((v, has) ->
            say.setBackground(roundStroke(0xFFFFFFFF, has ? 0xFFBFBFBF : 0xFFD9D9D9, 6)));
        LinearLayout.LayoutParams sp = lp(0, dp(40)); sp.weight = 1; say.setLayoutParams(sp); bottom.addView(say);
        TextView holdBtn = tv("按住 说话", 16, INK, true);
        holdBtn.setGravity(Gravity.CENTER);
        holdBtn.setBackground(roundStroke(0xFFFFFFFF, 0xFFD9D9D9, 6)); holdBtn.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams hbP = lp(0, dp(40)); hbP.weight = 1; holdBtn.setLayoutParams(hbP);
        holdBtn.setVisibility(View.GONE);
        bottom.addView(holdBtn);
        final View[] chatPanelRef = new View[1];
        final View[] plusPanelRef = new View[1];
        FrameLayout emojiBox = new FrameLayout(this);
        IconView chatEmoji = new IconView(this, "emoji", 0xFF262626);
        emojiBox.addView(chatEmoji, new FrameLayout.LayoutParams(dp(29), dp(29), Gravity.CENTER));
        LinearLayout.LayoutParams emojiBoxP = lp(dp(40), dp(40)); emojiBoxP.setMargins(dp(4), 0, 0, 0);
        emojiBox.setLayoutParams(emojiBoxP);
        emojiBox.setContentDescription("表情");
        emojiBox.setOnClickListener(v -> {
            if (voiceMode[0] && applyVoiceModeRef[0] != null) applyVoiceModeRef[0].onChange(false);
            int fromPlusH = hidePanelInstant(plusPanelRef[0]);
            toggleEmojiPanel(chatPanelRef[0], say, fromPlusH);
        });
        bottom.addView(emojiBox);
        FrameLayout plusBox = new FrameLayout(this);
        IconView plusIcon = new IconView(this, "pluscircle", 0xFF262626);
        plusBox.addView(plusIcon, new FrameLayout.LayoutParams(dp(29), dp(29), Gravity.CENTER));
        plusBox.setLayoutParams(lp(dp(40), dp(40)));
        plusBox.setContentDescription("更多功能");
        plusBox.setOnClickListener(v -> {
            int fromEmojiH = hidePanelInstant(chatPanelRef[0]);
            View panel = plusPanelRef[0];
            if (panel == null) return;
            if (panel.getVisibility() == View.VISIBLE) { swapPanelToKeyboard(panel, say); activePlusPanel = null; }
            else {
                hideKeyboard(say);
                activePlusPanel = panel;
                panelIn(panel, fromEmojiH);
                // 微信式：加号网格图标依次淡入上移
                if (panel.getTag() instanceof java.util.List) {
                    java.util.List<?> cells = (java.util.List<?>) panel.getTag();
                    for (int i = 0; i < cells.size(); i++) {
                        View cell = (View) cells.get(i);
                        cell.animate().cancel();
                        cell.setAlpha(0f); cell.setTranslationY(dp(16));
                        cell.animate().alpha(1f).translationY(0).setStartDelay(40L + i * 35L)
                            .setDuration(260)
                            .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
                    }
                }
            }
        });
        bottom.addView(plusBox);
        TextView send = sendCapsule();
        LinearLayout.LayoutParams chatSendP = lp(-2, dp(36)); chatSendP.setMargins(dp(4), 0, 0, 0); send.setLayoutParams(chatSendP);
        send.setVisibility(View.GONE);
        send.setOnClickListener(v -> {
            String s = say.getText().toString().trim(); if (s.isEmpty()) return;
            if (!canSendChat(peer, true)) return;
            String out = pendingQuote[0] == null ? s : "\u0001Q\u0001" + pendingQuote[0] + "\u0001" + s;
            db.addMessage(me(), peer, out, true);
            pendingChatAnimPeer = peer;
            popOverlay(); showChat(peer);
        });
        bottom.addView(send);
        final boolean[] sendShown = {false};
        final Runnable refreshSend = () -> {
            boolean has = !say.getText().toString().trim().isEmpty();
            boolean show = has && !voiceMode[0];
            send.setVisibility(show ? View.VISIBLE : View.GONE);
            plusBox.setVisibility(show ? View.GONE : View.VISIBLE);
            if (show && !sendShown[0]) {
                send.animate().cancel(); send.setScaleX(0.7f); send.setScaleY(0.7f); send.setAlpha(0f);
                send.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(200)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.8f)).start();
            }
            sendShown[0] = show;
        };
        say.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                refreshSend.run();
                // 微信群聊 @成员：刚输入 @ 就弹成员列表，选完插入 @昵称
                if (isGroupPeer(peer) && c == 1 && b == 0 && a < s.length() && s.charAt(a) == '@')
                    say.post(() -> showGroupMentionPicker(peer, say));
            }
            public void afterTextChanged(Editable s) {}
        });
        bottomWrap.addView(bottom, new FrameLayout.LayoutParams(-1, -2));
        page.addView(bottomWrap);
        // 底部取消区（录音时出现在输入栏下方，微信式：上滑到这里松手取消）
        TextView cancelZone = tv("松开手指，取消发送", 16, 0xFFFFFFFF, true);
        cancelZone.setGravity(Gravity.CENTER);
        cancelZone.setBackgroundColor(0xFF9AA39B);
        cancelZone.setPadding(0, dp(30), 0, dp(30));
        cancelZone.setVisibility(View.GONE);
        page.addView(cancelZone);
        // 声波/键盘切换：图标、输入框、按住说话同帧切换，不等动画、不残留面板
        applyVoiceModeRef[0] = toVoice -> {
            voiceMode[0] = toVoice;
            voiceIcon.setVisibility(toVoice ? View.GONE : View.VISIBLE);
            keyboardIcon.setVisibility(toVoice ? View.VISIBLE : View.GONE);
            // 微信式切换：图标翻一下，输入框/按住说话淡入
            voiceBox.animate().cancel(); voiceBox.setScaleX(0.6f); voiceBox.setScaleY(0.6f);
            voiceBox.animate().scaleX(1f).scaleY(1f).setDuration(220)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.8f)).start();
            View shown = toVoice ? holdBtn : say;
            shown.animate().cancel(); shown.setAlpha(0.3f);
            shown.animate().alpha(1f).setDuration(180).start();
            voiceBox.setContentDescription(toVoice ? "切换打字输入" : "切换语音输入");
            say.setVisibility(toVoice ? View.GONE : View.VISIBLE);
            holdBtn.setVisibility(toVoice ? View.VISIBLE : View.GONE);
            if (chatPanelRef[0] != null) { chatPanelRef[0].animate().cancel(); chatPanelRef[0].setVisibility(View.GONE); if (activeEmojiPanel == chatPanelRef[0]) activeEmojiPanel = null; }
            if (plusPanelRef[0] != null) { plusPanelRef[0].animate().cancel(); plusPanelRef[0].setVisibility(View.GONE); if (activePlusPanel == plusPanelRef[0]) activePlusPanel = null; }
            refreshSend.run();
            if (toVoice) { say.clearFocus(); hideKeyboard(say); }
            else focusSay(say);
        };
        // 按住说话：录音、松手发送、上滑到底部取消区松手取消
        final android.media.MediaRecorder[] recorder = new android.media.MediaRecorder[1];
        final String[] recPath = {null};
        final long[] recStart = {0};
        final boolean[] recCancel = {false};
        holdBtn.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (!canSendChat(peer, true)) return true;
                    if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 4201);
                        toast("先允许录音权限，再按住说话");
                        return true;
                    }
                    try {
                        java.io.File dir = new java.io.File(getFilesDir(), "voice"); dir.mkdirs();
                        java.io.File f = new java.io.File(dir, "voice_" + System.currentTimeMillis() + ".m4a");
                        recPath[0] = f.getAbsolutePath();
                        android.media.MediaRecorder mr = new android.media.MediaRecorder();
                        mr.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);
                        mr.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4);
                        mr.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);
                        mr.setAudioEncodingBitRate(64000);
                        mr.setAudioSamplingRate(44100);
                        mr.setOutputFile(recPath[0]);
                        mr.prepare(); mr.start();
                        recorder[0] = mr; recStart[0] = System.currentTimeMillis(); recCancel[0] = false;
                        holdBtn.setText("松开 发送，上滑取消");
                        holdBtn.setBackground(round(0xFFDEDEDE, 6));
                        startVoiceOverlay();
                        vibrate();
                    } catch (Exception ex) {
                        toast("录音没启动起来");
                        recorder[0] = null;
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (recorder[0] != null) {
                        boolean inCancel = updateVoiceSlide(e.getY() - holdBtn.getHeight() / 2f);
                        if (inCancel != recCancel[0]) {
                            recCancel[0] = inCancel;
                            holdBtn.setText(inCancel ? "松开手指，取消发送" : "松开 发送，上滑取消");
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                    holdBtn.setText("按住 说话");
                    holdBtn.setBackground(roundStroke(0xFFFFFFFF, 0xFFD9D9D9, 6));
                    if (recorder[0] != null) {
                        long durMs = System.currentTimeMillis() - recStart[0];
                        boolean cancel = recCancel[0] || e.getActionMasked() == MotionEvent.ACTION_CANCEL;
                        int mode = cancel ? 0 : durMs < 800 ? 2 : 1;
                        // 松手第一帧先变形退场，录音停止放后台，不卡动画（v64）
                        finishVoiceOverlay(mode);
                        final android.media.MediaRecorder mr = recorder[0];
                        final String path = recPath[0];
                        recorder[0] = null;
                        new Thread(() -> {
                            try { mr.stop(); } catch (Exception ignored) {}
                            try { mr.release(); } catch (Exception ignored) {}
                            if (mode != 1) {
                                if (path != null) new java.io.File(path).delete();
                                return;
                            }
                            runOnUiThread(() -> {
                                int dur = (int) Math.max(1, Math.round(durMs / 1000.0));
                                db.addMessage(me(), peer, "[语音]", true, "voice", path, dur);
                                if (!overlays.isEmpty() && overlays.peek() == page) {
                                    pendingChatAnimPeer = peer;
                                    popOverlay(); showChat(peer);
                                }
                            });
                        }).start();
                    } else stopVoiceOverlay();
                    return true;
            }
            return false;
        });
        // 加号面板（微信式网格）：相册 / 拍摄 / 视频通话 / 位置 / 文件
        LinearLayout plusPanel = col();
        plusPanel.setBackgroundColor(0xFFF7F7F7);
        plusPanel.setPadding(dp(14), dp(14), dp(14), dp(16)); // v74 上下收紧，底部不再大空白
        plusPanel.setVisibility(View.GONE);
        plusPanel.setLayoutParams(lp(-1, -2)); // v93 加号面板满宽
        final java.util.List<View> plusCells = new ArrayList<>();
        String[][] plusItems = {
            {"相册", "image", "album"}, {"拍摄", "camera", "camera"},
            {"视频通话", "video", "call"}, {"位置", "pin", "location"},
            {"文件", "file", "file"},
        };
        for (int r = 0; r < 2; r++) {
            LinearLayout gridRow = row(); gridRow.setGravity(Gravity.TOP);
            if (r > 0) gridRow.setPadding(0, dp(14), 0, 0);
            for (int c = 0; c < 4; c++) {
                int idx = r * 4 + c;
                LinearLayout cell = col(); cell.setGravity(Gravity.CENTER_HORIZONTAL);
                LinearLayout.LayoutParams cellP = lp(0, -2); cellP.weight = 1; cell.setLayoutParams(cellP);
                if (idx < plusItems.length) {
                    String[] item = plusItems[idx];
                    FrameLayout iconBox = new FrameLayout(this);
                    iconBox.setBackground(roundStroke(0xFFFFFFFF, 0xFFE5E5E5, 16));
                    iconBox.setElevation(dp(1));
                    IconView iv = new IconView(this, item[1], 0xFF262626);
                    iconBox.addView(iv, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
                    iconBox.setLayoutParams(lp(dp(60), dp(60)));
                    cell.addView(iconBox);
                    TextView lab = tv(item[0], 12, 0xFF666666, false);
                    lab.setGravity(Gravity.CENTER); lab.setPadding(0, dp(6), 0, 0);
                    cell.addView(lab);
                    plusCells.add(cell);
                    final String key = item[2];
                    cell.setOnClickListener(v -> {
                        if (!canSendChat(peer, true)) return;
                        plusPanel.setVisibility(View.GONE); activePlusPanel = null;
                        if (key.equals("album")) pickChatMedia(peer);
                        else if (key.equals("camera")) pickChatCamera(peer);
                        else if (key.equals("file")) pickChatFile(peer);
                        else if (key.equals("location")) showChatLocationChoice(peer);
                        else if (key.equals("call")) showCallChoice(peer);
                    });
                }
                gridRow.addView(cell);
            }
            plusPanel.addView(gridRow);
        }
        plusPanelRef[0] = plusPanel;
        plusPanel.setTag(plusCells);
        page.addView(plusPanel);
        View chatPanel = makeEmojiPanel(say);
        chatPanelRef[0] = chatPanel;
        page.addView(chatPanel);
        say.setOnClickListener(v -> {
            if (chatPanel.getVisibility() == View.VISIBLE) { swapPanelToKeyboard(chatPanel, say); return; }
            if (plusPanel.getVisibility() == View.VISIBLE) { swapPanelToKeyboard(plusPanel, say); activePlusPanel = null; return; }
            focusSay(say);
        });
        // v87 点聊天空白区域：输入框下面的面板（加号/表情）消失，键盘一并收起。
        // 旧版空白区根本没接点击，面板只能点图标关。气泡/头像自己消费触摸，
        // 不会走到这里；滑动（位移超阈值）不触发，只认轻点。
        final float[] blankDown = new float[3];
        sv.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                blankDown[0] = e.getX(); blankDown[1] = e.getY();
                blankDown[2] = e.getEventTime();
            } else if (a == MotionEvent.ACTION_UP) {
                float dx = e.getX() - blankDown[0], dy = e.getY() - blankDown[1];
                if (dx * dx + dy * dy < dp(12) * dp(12) && e.getEventTime() - blankDown[2] < 400
                        && (plusPanel.getVisibility() == View.VISIBLE
                            || chatPanel.getVisibility() == View.VISIBLE || keyboardUp)) {
                    if (plusPanel.getVisibility() == View.VISIBLE) { panelOut(plusPanel); activePlusPanel = null; }
                    if (chatPanel.getVisibility() == View.VISIBLE) { panelOut(chatPanel); activeEmojiPanel = null; }
                    hideKeyboard(say);
                    say.clearFocus();
                }
            }
            return false;
        });

        // 长按气泡（v69）：自己和对方所有气泡（文字/语音/通话/位置/文件/照片/视频/转发帖子）
        // 都出黑色菜单；多选模式下点气泡勾选/取消，不再触发播放/打开。
        final TextView[] multiCountTv = {null};
        final View[] multiForwardTv = {null};
        final View[] multiLongTv = {null};
        final View[] multiDeleteTv = {null};
        multiCountTv[0] = peerName;
        Runnable refreshMultiBar = () -> {
            int n = multiSelected.size();
            if (multiCountTv[0] != null) multiCountTv[0].setText("已选 " + n + " 条");
            if (multiForwardTv[0] != null) multiForwardTv[0].setAlpha(n > 0 ? 1f : 0.4f);
            if (multiLongTv[0] != null) multiLongTv[0].setAlpha(n > 0 ? 1f : 0.4f);
            if (multiDeleteTv[0] != null) multiDeleteTv[0].setAlpha(n > 0 ? 1f : 0.4f);
        };
        for (Object[] info : bubbleInfos) {
            final Msg m = (Msg) info[0];
            final View bubble = (View) info[1];
            final LinearLayout line = (LinearLayout) info[2];
            if (multiMode) {
                View.OnClickListener toggle = v -> {
                    boolean nowSel;
                    if (multiSelected.contains(m.id)) { multiSelected.remove(m.id); nowSel = false; }
                    else { multiSelected.add(m.id); nowSel = true; }
                    FrameLayout check = multiChecks.get(m.id);
                    if (check != null) {
                        GradientDrawable ring = new GradientDrawable(); ring.setShape(GradientDrawable.OVAL);
                        ring.setColor(nowSel ? 0xFF07C160 : 0x00000000);
                        ring.setStroke(Math.max(1, dp(1)), nowSel ? 0xFF07C160 : 0xFFB9C4B9);
                        check.setBackground(ring);
                        if (check.getChildCount() > 0) check.getChildAt(0).setVisibility(nowSel ? View.VISIBLE : View.INVISIBLE);
                        bounce(check);
                    }
                    vibrate();
                    refreshMultiBar.run();
                };
                setClickRecursive(bubble, toggle);
                FrameLayout check = multiChecks.get(m.id);
                if (check != null) check.setOnClickListener(toggle);
                line.setOnClickListener(toggle);
            } else {
                Runnable[] actions = new Runnable[5];
                actions[0] = () -> { // 引用
                    pendingQuote[0] = (m.mine ? "我" : isGroupPeer(peer) ? groupMemberDisplay(peer, m.sender) : displayName(peer)) + "：" + msgText(m);
                    quoteTv.setText("引用 " + pendingQuote[0]);
                    quoteBar.setVisibility(View.VISIBLE);
                    if (voiceMode[0] && applyVoiceModeRef[0] != null) applyVoiceModeRef[0].onChange(false);
                    focusSay(say);
                };
                actions[1] = () -> { // 删除这一条（原地淡出移除，不跳位置）
                    db.deleteMessage(me(), peer, m.id);
                    invalidateTabs(3);
                    line.animate().alpha(0f).setDuration(180)
                        .withEndAction(() -> body.removeView(line)).start();
                    toast("已删除");
                };
                actions[2] = () -> { // 选择文字：原气泡里直接选，整段先选中出拖动手柄
                    exitSelect.run();
                    TextView target = bubble instanceof TextView ? (TextView) bubble
                        : bubble.getTag() instanceof TextView ? (TextView) bubble.getTag() : null;
                    if (target != null) {
                        selectingTv[0] = target;
                        selectPreview.setVisibility(View.GONE);
                        target.setText(target.getText(), TextView.BufferType.SPANNABLE);
                        target.setTextIsSelectable(true);
                        target.setHighlightColor(0xFFBFE3C8);
                        target.requestFocus();
                        target.post(() -> {
                            if (target.getText() instanceof android.text.Spannable)
                                android.text.Selection.setSelection((android.text.Spannable) target.getText(), 0, target.getText().length());
                        });
                    } else {
                        selectPreview.setVisibility(View.VISIBLE);
                        selectPreview.setText(msgText(m), TextView.BufferType.SPANNABLE);
                        selectPreview.setTextIsSelectable(true);
                        selectPreview.setHighlightColor(0xFFBFE3C8);
                        selectPreview.requestFocus();
                        selectPreview.post(() -> {
                            if (selectPreview.getText() instanceof android.text.Spannable)
                                android.text.Selection.setSelection((android.text.Spannable) selectPreview.getText(), 0, selectPreview.getText().length());
                        });
                    }
                    selectBar.setVisibility(View.VISIBLE);
                };
                actions[3] = () -> { // 多选
                    multiChatPeer = peer;
                    multiSelected.clear(); multiSelected.add(m.id);
                    chatRestoreScrollY = sv.getScrollY(); chatRefreshNoSlide = true;
                    popOverlay(); showChat(peer);
                };
                actions[4] = () -> { // 撤回（只有自己发的）
                    if (!m.mine) return;
                    if (playingVoicePath != null && playingVoicePath.equals(m.media)) {
                        if (voicePlayer != null) { try { voicePlayer.stop(); } catch (Exception ignored) {} voicePlayer.release(); voicePlayer = null; }
                        stopVoiceAnim();
                    }
                    db.recallMessage(m.id);
                    invalidateTabs(3);
                    // v70 撤回不闪：原地把这一行换成「你撤回了一条消息」，
                    // 不再 popOverlay+showChat 整页重建（旧版整页闪一下/滑入），
                    // 也不弹 toast；滚动位置和其余气泡全程不动。
                    int idx = body.indexOfChild(line);
                    if (idx >= 0) {
                        TextView rt = tv("你撤回了一条消息", 12, 0xFF9AA39B, false);
                        rt.setGravity(Gravity.CENTER);
                        rt.setPadding(0, dp(7), 0, dp(7));
                        rt.setAlpha(0f);
                        body.removeView(line);
                        body.addView(rt, idx);
                        rt.animate().alpha(1f).setDuration(200).start();
                    }
                };
                setLongPressRecursive(bubble, v -> {
                    vibrate();
                    bubble.animate().cancel();
                    bubble.setScaleX(0.97f); bubble.setScaleY(0.97f);
                    bubble.animate().scaleX(1f).scaleY(1f).setDuration(220)
                        .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
                    showChatMsgMenu(peer, m, bubble, actions);
                    return true;
                });
            }
        }
        if (multiMode) {
            // 微信多选底栏：底下转发 / 生成长图 / 删除三格（图标上、文字下，等宽平分），
            // 取消与已选条数在顶栏。未选时整格变淡，选中恢复。
            bottomWrap.setVisibility(View.GONE);
            LinearLayout multiBar = row(); multiBar.setBackgroundColor(0xFFFFFFFF);
            multiBar.setPadding(0, dp(8), 0, dp(10));
            multiBar.setElevation(0);
            LinearLayout multiForward = col(); multiForward.setGravity(Gravity.CENTER_HORIZONTAL);
            IconView mfIc = new IconView(this, "sendplane", 0xFF262626);
            mfIc.setLayoutParams(lp(dp(26), dp(26))); multiForward.addView(mfIc);
            TextView mfLab = tv("转发", 12, 0xFF262626, false);
            mfLab.setGravity(Gravity.CENTER); mfLab.setPadding(0, dp(3), 0, 0);
            multiForward.addView(mfLab);
            LinearLayout.LayoutParams mfP = lp(0, -2); mfP.weight = 1; multiForward.setLayoutParams(mfP);
            multiForward.setOnClickListener(v -> {
                if (multiSelected.isEmpty()) { toast("先选一条消息"); return; }
                java.util.List<Msg> picked = new ArrayList<>();
                for (Object[] info : bubbleInfos) {
                    Msg mm = (Msg) info[0];
                    if (multiSelected.contains(mm.id)) picked.add(mm);
                }
                showForwardModeChoice(peer, picked, () -> {
                    multiChatPeer = null; multiSelected.clear(); multiChatPage = null;
                    chatRestoreScrollY = sv.getScrollY(); chatRefreshNoSlide = true;
                    popOverlay(); showChat(peer);
                });
            });
            multiBar.addView(multiForward);
            multiForwardTv[0] = multiForward;
            LinearLayout multiLong = col(); multiLong.setGravity(Gravity.CENTER_HORIZONTAL);
            IconView mlIc = new IconView(this, "longimage", 0xFF262626);
            mlIc.setLayoutParams(lp(dp(26), dp(26))); multiLong.addView(mlIc);
            TextView mlLab = tv("生成长图", 12, 0xFF262626, false);
            mlLab.setGravity(Gravity.CENTER); mlLab.setPadding(0, dp(3), 0, 0);
            multiLong.addView(mlLab);
            LinearLayout.LayoutParams mlP = lp(0, -2); mlP.weight = 1; multiLong.setLayoutParams(mlP);
            multiLong.setContentDescription("生成长图并保存到手机");
            multiLong.setOnClickListener(v -> {
                if (multiSelected.isEmpty()) { toast("先选一条消息"); return; }
                java.util.List<Msg> picked = new ArrayList<>();
                for (Object[] info : bubbleInfos) {
                    Msg mm = (Msg) info[0];
                    if (multiSelected.contains(mm.id)) picked.add(mm);
                }
                generateLongImage(peer, picked);
            });
            multiBar.addView(multiLong);
            multiLongTv[0] = multiLong;
            LinearLayout multiDelete = col(); multiDelete.setGravity(Gravity.CENTER_HORIZONTAL);
            IconView mdIc = new IconView(this, "trash", 0xFF262626);
            mdIc.setLayoutParams(lp(dp(26), dp(26))); multiDelete.addView(mdIc);
            TextView mdLab = tv("删除", 12, 0xFF262626, false);
            mdLab.setGravity(Gravity.CENTER); mdLab.setPadding(0, dp(3), 0, 0);
            multiDelete.addView(mdLab);
            LinearLayout.LayoutParams mdP = lp(0, -2); mdP.weight = 1; multiDelete.setLayoutParams(mdP);
            multiDelete.setOnClickListener(v -> {
                if (multiSelected.isEmpty()) { toast("先选一条消息"); return; }
                for (Long id : new ArrayList<>(multiSelected)) db.deleteMessage(me(), peer, id);
                invalidateTabs(3);
                multiChatPeer = null; multiSelected.clear(); multiChatPage = null;
                chatRestoreScrollY = sv.getScrollY(); chatRefreshNoSlide = true;
                popOverlay(); showChat(peer);
                toast("已删除");
            });
            multiBar.addView(multiDelete);
            multiDeleteTv[0] = multiDelete;
            multiBar.setLayoutParams(lp(-1, -2));
            page.addView(multiBar, page.indexOfChild(bottomWrap));
            refreshMultiBar.run();
        }
        pushOverlay(page);
        if (chatRefreshNoSlide) { chatRefreshNoSlide = false; return; }
        // 微信式进聊天：页面从右滑入淡入
        page.setTranslationX(dp(40)); page.setAlpha(0.5f);
        page.animate().translationX(0).alpha(1f).setDuration(260)
            .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
    }


    // 点位置（微信式）：发送位置 / 共享实时位置 / 取消
    void showChatLocationChoice(String peer) {
        boolean sharing = prefs.getBoolean(acctKey("share_loc_", peer), false);
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col();
        sheet.setPadding(dp(12), 0, dp(12), dp(14));
        LinearLayout card = col(); card.setBackground(softCard(22)); softElev(card, 10);
        final Runnable[] closer = new Runnable[1];
        String[][] opts = {{"pin", "发送位置"}, {"nav", sharing ? "停止共享实时位置" : "共享实时位置"}};
        for (int i = 0; i < opts.length; i++) {
            final int idx = i;
            if (i > 0) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F3F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(18), 0, dp(18), 0); div.setLayoutParams(divP); card.addView(div);
            }
            LinearLayout line = row(); line.setGravity(Gravity.CENTER);
            line.setPadding(dp(16), dp(17), dp(16), dp(17));
            IconView ic = new IconView(this, opts[i][0], 0xFF111111);
            ic.setLayoutParams(lp(dp(23), dp(23))); line.addView(ic);
            TextView lab = tv(opts[i][1], 16, 0xFF111111, false);
            lab.setPadding(dp(10), 0, 0, 0); line.addView(lab);
            pressBg(line);
            line.setOnClickListener(v -> {
                if (closer[0] != null) closer[0].run();
                new android.os.Handler().postDelayed(() -> {
                    if (idx == 0) showSendLocation(peer);
                    else if (sharing) {
                        prefs.edit().putBoolean(acctKey("share_loc_", peer), false).apply();
                        db.addMessage(me(), peer, "已停止共享实时位置", true, "location", "", 0);
                        pendingChatAnimPeer = peer; popOverlay(); showChat(peer);
                    } else showShareLocation(peer);
                }, 280);
            });
            card.addView(line);
        }
        sheet.addView(card);
        TextView cancel = tv("取消", 16, INK, true);
        cancel.setGravity(Gravity.CENTER); cancel.setBackground(softCard(22)); softElev(cancel, 6);
        cancel.setPadding(dp(16), dp(15), dp(16), dp(15));
        LinearLayout.LayoutParams cancelP = lp(-1, -2); cancelP.setMargins(0, dp(10), 0, 0); cancel.setLayoutParams(cancelP);
        sheet.addView(cancel);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        cancel.setOnClickListener(v -> closer[0].run());
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }

    // 发送位置：地图上点选（本地演示地图）+ 常用地点 + 自己写，选好发送给对方
    void showSendLocation(String peer) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20));
        sheet.setClipToOutline(true);
        sheet.setPadding(dp(16), dp(10), dp(16), dp(20));
        View grab = new View(this);
        grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(10));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        TextView title = tv("发送位置", 16, INK, true);
        title.setPadding(0, 0, 0, dp(4)); sheet.addView(title);
        TextView note = tv("在地图上点一下选位置（本地演示地图，真定位需接云后端）", 12, SUB, false);
        note.setPadding(0, 0, 0, dp(10)); sheet.addView(note);
        final String[] selected = {"示例大学"};
        final float[] pin = {0.52f, 0.46f};
        final TextView[] selTv = new TextView[1];
        View map = new View(this) {
            @Override protected void onDraw(Canvas cv) {
                float w = getWidth(), h = getHeight();
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setColor(0xFFE9F1E4); cv.drawRect(0, 0, w, h, paint);
                paint.setColor(0xFFD6E8C8);
                cv.drawRect(0, h * 0.62f, w * 0.42f, h, paint);
                cv.drawRect(w * 0.68f, 0, w, h * 0.34f, paint);
                paint.setColor(0xFFBFD9EA);
                Path river = new Path();
                river.moveTo(0, h * 0.78f); river.quadTo(w * 0.4f, h * 0.6f, w, h * 0.86f);
                river.lineTo(w, h); river.lineTo(0, h); river.close();
                cv.drawPath(river, paint);
                paint.setColor(0xFFFFFFFF); paint.setStrokeWidth(dp(10)); paint.setStrokeCap(Paint.Cap.ROUND);
                cv.drawLine(0, h * 0.32f, w, h * 0.26f, paint);
                cv.drawLine(w * 0.3f, 0, w * 0.38f, h, paint);
                cv.drawLine(w * 0.72f, 0, w * 0.64f, h, paint);
                cv.drawLine(0, h * 0.58f, w, h * 0.52f, paint);
                paint.setStrokeWidth(dp(5)); paint.setColor(0xFFF6E7B8);
                cv.drawLine(0, h * 0.45f, w, h * 0.4f, paint);
                paint.setColor(0xFF9DB3A4); paint.setTextSize(dp(11));
                cv.drawText("示例大学", w * 0.4f, h * 0.3f, paint);
                cv.drawText("示例城区", w * 0.08f, h * 0.52f, paint);
                cv.drawText("示例河", w * 0.78f, h * 0.82f, paint);
                float px = pin[0] * w, py = pin[1] * h;
                paint.setColor(0x33000000);
                cv.drawOval(new RectF(px - dp(12), py + dp(14), px + dp(12), py + dp(22)), paint);
                paint.setColor(0xFFFA5151);
                cv.drawCircle(px, py - dp(8), dp(13), paint);
                Path tri = new Path();
                tri.moveTo(px - dp(9), py + dp(2)); tri.lineTo(px + dp(9), py + dp(2)); tri.lineTo(px, py + dp(18)); tri.close();
                cv.drawPath(tri, paint);
                paint.setColor(0xFFFFFFFF);
                cv.drawCircle(px, py - dp(8), dp(5), paint);
            }
            @Override public boolean onTouchEvent(MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN || e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    pin[0] = Math.max(0.04f, Math.min(0.96f, e.getX() / Math.max(1, getWidth())));
                    pin[1] = Math.max(0.06f, Math.min(0.94f, e.getY() / Math.max(1, getHeight())));
                    selected[0] = "地图选点 · 示例大学附近（演示）";
                    if (selTv[0] != null) selTv[0].setText(selected[0]);
                    invalidate();
                    return true;
                }
                return super.onTouchEvent(e);
            }
        };
        map.setBackground(roundStroke(0xFFE9F1E4, 0xFFD8E4D8, 16));
        map.setClipToOutline(true);
        map.setLayoutParams(lp(-1, dp(230)));
        sheet.addView(map);
        selTv[0] = tv(selected[0], 15, INK, true);
        selTv[0].setPadding(0, dp(12), 0, dp(4)); sheet.addView(selTv[0]);
        String[] places = {"示例大学", "示例城区", "图书馆", "食堂", "宿舍楼下", "操场"};
        LinearLayout list = col();
        for (int i = 0; i < places.length; i++) {
            final String place = places[i];
            if (i > 0) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F2F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(30), 0, 0, 0); div.setLayoutParams(divP); list.addView(div);
            }
            LinearLayout line = row(); line.setPadding(0, dp(10), 0, dp(10));
            IconView pinIc = new IconView(this, "pin", SUB); pinIc.setLayoutParams(lp(dp(20), dp(20))); line.addView(pinIc);
            TextView lab = tv(place, 15, INK, false); lab.setPadding(dp(10), 0, 0, 0); line.addView(lab);
            pressBg(line);
            line.setOnClickListener(v -> { selected[0] = place; selTv[0].setText(place); });
            list.addView(line);
        }
        ScrollView sv = new ScrollView(this); sv.addView(list);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER); sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(lp(-1, dp(150)));
        sheet.addView(sv);
        LinearLayout custom = row(); custom.setPadding(0, dp(8), 0, 0);
        EditText customIn = input("自己写地点", false);
        LinearLayout.LayoutParams cip = lp(0, -2); cip.weight = 1; customIn.setLayoutParams(cip);
        custom.addView(customIn);
        sheet.addView(custom);
        TextView sendBtn = tv("发送位置", 15, 0xFFFFFFFF, true);
        sendBtn.setGravity(Gravity.CENTER); sendBtn.setBackground(round(0xFF147A45, 20));
        sendBtn.setPadding(0, dp(13), 0, dp(13));
        LinearLayout.LayoutParams sendP = lp(-1, -2); sendP.setMargins(0, dp(14), 0, 0); sendBtn.setLayoutParams(sendP);
        sheet.addView(sendBtn);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        Runnable closer = sheetCloser(dim, sheet);
        activeSheetClose = closer;
        dim.setOnClickListener(v -> closer.run());
        sheet.setOnClickListener(v -> {});
        sendBtn.setOnClickListener(v -> {
            if (!canSendChat(peer, true)) return;
            String place = customIn.getText().toString().trim();
            if (place.isEmpty()) place = selected[0];
            final String placeF = place;
            closer.run();
            new android.os.Handler().postDelayed(() -> {
                db.addMessage(me(), peer, placeF, true, "location", "", 0);
                pendingChatAnimPeer = peer; popOverlay(); showChat(peer);
            }, 300);
        });
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }

    // 共享实时位置（微信式演示）：开始后发一条共享卡片，可在位置弹窗里停止
    void showShareLocation(String peer) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col();
        sheet.setPadding(dp(12), 0, dp(12), dp(14));
        LinearLayout card = col(); card.setBackground(softCard(22)); softElev(card, 10);
        card.setPadding(dp(22), dp(22), dp(22), dp(20));
        LinearLayout head = row(); head.setGravity(Gravity.CENTER);
        head.addView(avatar(me(), 44));
        IconView nav = new IconView(this, "nav", GREEN);
        LinearLayout.LayoutParams navP = lp(dp(26), dp(26)); navP.setMargins(dp(14), 0, dp(14), 0); nav.setLayoutParams(navP);
        head.addView(nav);
        head.addView(avatar(peer, 44));
        card.addView(head);
        TextView title = tv("共享实时位置", 17, INK, true);
        title.setGravity(Gravity.CENTER); title.setPadding(0, dp(16), 0, 0); card.addView(title);
        TextView msg = tv("开始后，对方能看到你的位置（本地演示，需接云后端和定位权限才能真共享）。\n演示位置：示例大学", 13, SUB, false);
        msg.setGravity(Gravity.CENTER); msg.setLineSpacing(dp(3), 1f);
        msg.setPadding(0, dp(10), 0, 0); card.addView(msg);
        TextView start = tv("开始共享", 15, 0xFFFFFFFF, true);
        start.setGravity(Gravity.CENTER); start.setBackground(round(0xFF147A45, 20));
        start.setPadding(0, dp(13), 0, dp(13));
        LinearLayout.LayoutParams startP = lp(-1, -2); startP.setMargins(0, dp(18), 0, 0); start.setLayoutParams(startP);
        card.addView(start);
        sheet.addView(card);
        TextView cancel = tv("取消", 16, INK, true);
        cancel.setGravity(Gravity.CENTER); cancel.setBackground(softCard(22)); softElev(cancel, 6);
        cancel.setPadding(dp(16), dp(15), dp(16), dp(15));
        LinearLayout.LayoutParams cancelP = lp(-1, -2); cancelP.setMargins(0, dp(10), 0, 0); cancel.setLayoutParams(cancelP);
        sheet.addView(cancel);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        Runnable closer = sheetCloser(dim, sheet);
        activeSheetClose = closer;
        dim.setOnClickListener(v -> closer.run());
        sheet.setOnClickListener(v -> {});
        cancel.setOnClickListener(v -> closer.run());
        start.setOnClickListener(v -> {
            if (!canSendChat(peer, true)) return;
            prefs.edit().putBoolean(acctKey("share_loc_", peer), true).apply();
            closer.run();
            new android.os.Handler().postDelayed(() -> {
                db.addMessage(me(), peer, "共享实时位置 · 示例大学（演示）", true, "location", "", 0);
                pendingChatAnimPeer = peer; popOverlay(); showChat(peer);
                toast("已开始共享（演示），点位置可停止");
            }, 300);
        });
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }

    // 视频通话入口（微信式）：点加号里的视频通话，先选视频通话还是语音通话
    void showCallChoice(String peer) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col();
        sheet.setPadding(dp(12), 0, dp(12), dp(14));
        LinearLayout card = col(); card.setBackground(softCard(22)); softElev(card, 10);
        final Runnable[] closer = new Runnable[1];
        String[][] opts = {{"video", "视频通话"}, {"phone", "语音通话"}};
        for (int i = 0; i < opts.length; i++) {
            final boolean video = i == 0;
            if (i > 0) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F3F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(18), 0, dp(18), 0); div.setLayoutParams(divP); card.addView(div);
            }
            LinearLayout line = row(); line.setGravity(Gravity.CENTER);
            line.setPadding(dp(16), dp(17), dp(16), dp(17));
            IconView ic = new IconView(this, opts[i][0], INK);
            ic.setLayoutParams(lp(dp(24), dp(24))); line.addView(ic);
            TextView lab = tv(opts[i][1], 16, INK, false);
            lab.setPadding(dp(10), 0, 0, 0); line.addView(lab);
            pressBg(line);
            line.setOnClickListener(v -> {
                if (closer[0] != null) closer[0].run();
                showCallDemo(peer, video); // v71 不再 postDelayed 280ms 等弹层关完，点了立刻进通话页
            });
            card.addView(line);
        }
        sheet.addView(card);
        TextView cancel = tv("取消", 16, INK, true);
        cancel.setGravity(Gravity.CENTER); cancel.setBackground(softCard(22)); softElev(cancel, 6);
        cancel.setPadding(dp(16), dp(15), dp(16), dp(15));
        LinearLayout.LayoutParams cancelP = lp(-1, -2); cancelP.setMargins(0, dp(10), 0, 0); cancel.setLayoutParams(cancelP);
        sheet.addView(cancel);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        cancel.setOnClickListener(v -> closer[0].run());
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }

    // 通话控制按钮（微信式白圆/暗圆 + 下方文字）
    LinearLayout callBtn(String icon, String label, boolean white) {
        LinearLayout cell = col(); cell.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout circle = new FrameLayout(this);
        GradientDrawable cg = new GradientDrawable(); cg.setShape(GradientDrawable.OVAL);
        cg.setColor(white ? 0xFFFFFFFF : 0x66000000);
        circle.setBackground(cg); circle.setElevation(0); // v78 通话页零投影，最小化收缩不带阴影残影
        IconView iv = new IconView(this, icon, white ? 0xFF111111 : 0xFFFFFFFF);
        circle.addView(iv, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        circle.setLayoutParams(lp(dp(64), dp(64)));
        cell.addView(circle);
        TextView lab = tv(label, 12, 0xFFFFFFFF, false);
        lab.setGravity(Gravity.CENTER); lab.setPadding(0, dp(8), 0, 0);
        cell.addView(lab);
        cell.setLayoutParams(lp(dp(96), -2));
        pressScale(cell, circle);
        return cell;
    }
    // 微信式选中点击动画：按下缩小、松开弹簧回弹（不用大弹跳）
    void pressScale(View cell, View circle) {
        cell.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                circle.animate().cancel();
                circle.animate().scaleX(0.9f).scaleY(0.9f).setDuration(110).start();
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                circle.animate().cancel();
                circle.animate().scaleX(1f).scaleY(1f).setDuration(260)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
            }
            return false;
        });
    }
    void setCallBtn(LinearLayout cell, String icon, String label, boolean white) {
        FrameLayout circle = (FrameLayout) cell.getChildAt(0);
        GradientDrawable cg = new GradientDrawable(); cg.setShape(GradientDrawable.OVAL);
        cg.setColor(white ? 0xFFFFFFFF : 0x66000000);
        circle.setBackground(cg);
        IconView iv = (IconView) circle.getChildAt(0);
        // 图标类型不可变，换图标时重建一个
        circle.removeAllViews();
        IconView niv = new IconView(this, icon, white ? 0xFF111111 : 0xFFFFFFFF);
        circle.addView(niv, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        ((TextView) cell.getChildAt(1)).setText(label);
        // 选中切换：白圆/暗圆同帧换色，圆钮轻压回弹（微信式）
        circle.animate().cancel(); circle.setScaleX(0.9f); circle.setScaleY(0.9f);
        circle.animate().scaleX(1f).scaleY(1f).setDuration(260)
            .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
    }
    LinearLayout hangBtn(String label) {
        LinearLayout cell = col(); cell.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout circle = new FrameLayout(this);
        GradientDrawable cg = new GradientDrawable(); cg.setShape(GradientDrawable.OVAL);
        cg.setColor(0xFFFA5151);
        circle.setBackground(cg); circle.setElevation(0);
        IconView iv = new IconView(this, "phone", 0xFFFFFFFF);
        iv.setRotation(135f);
        circle.addView(iv, new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER));
        circle.setLayoutParams(lp(dp(68), dp(68)));
        cell.addView(circle);
        TextView lab = tv(label, 12, 0xFFFFFFFF, false);
        lab.setGravity(Gravity.CENTER); lab.setPadding(0, dp(8), 0, 0);
        cell.addView(lab);
        cell.setLayoutParams(lp(dp(96), -2));
        pressScale(cell, circle);
        cell.setOnClickListener(v -> endCall());
        return cell;
    }
    String callTimeText() {
        long sec = Math.max(0, (System.currentTimeMillis() - callStart) / 1000);
        return String.format("%02d:%02d", sec / 60, sec % 60);
    }
    // 本地演示通话界面（微信式）：没有云后端时不能真接通，明确标注，不假装对方接听
    void showCallDemo(String peer, boolean video) {
        if (callActive) {
            if (peer.equals(callPeer)) { restoreCall(); return; }
            toast("正在通话中，先挂断再打"); return;
        }
        if (!canSendChat(peer, true)) return;
        callPeer = peer; callVideo = video; callActive = true;
        callStart = System.currentTimeMillis();
        FrameLayout page = new FrameLayout(this);
        page.setClickable(true); page.setFocusable(true); // 整页吃触摸，点空处/最小化附近不穿透到聊天页头像进主页
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            video ? new int[]{0xFF3A4A3E, 0xFF18211B} : new int[]{0xFF2B3440, 0xFF101418});
        page.setBackground(bg);
        // 视频本地预览演示底纹（大圆光晕，示意摄像头画面）
        if (video) {
            View glow = new View(this);
            GradientDrawable gg = new GradientDrawable(); gg.setShape(GradientDrawable.OVAL);
            gg.setColor(0x22FFFFFF); glow.setBackground(gg);
            FrameLayout.LayoutParams glowP = new FrameLayout.LayoutParams(dp(340), dp(340), Gravity.CENTER);
            glowP.setMargins(0, 0, 0, dp(120));
            page.addView(glow, glowP);
        }
        // 左上最小化（小窗）图标
        FrameLayout pipBox = new FrameLayout(this); pipBox.setTag("callChrome");
        pipBox.setBackground(round(0x33000000, 10));
        IconView pip = new IconView(this, "pip", 0xFFFFFFFF);
        pipBox.addView(pip, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        FrameLayout.LayoutParams pipP = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP | Gravity.LEFT);
        pipP.setMargins(dp(16), dp(18) + root.getPaddingTop(), 0, 0);
        page.addView(pipBox, pipP);
        pipBox.setContentDescription("最小化");
        pipBox.setOnClickListener(v -> minimizeCall());
        // v77 翻转放右上角，与左上最小化同尺寸同边距同底色，上下左右对齐（仅视频通话）
        if (video) {
            FrameLayout flipBox = new FrameLayout(this); flipBox.setTag("callChrome");
            flipBox.setBackground(round(0x33000000, 10));
            IconView flip = new IconView(this, "flipcam", 0xFFFFFFFF);
            flipBox.addView(flip, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
            FrameLayout.LayoutParams flipP = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP | Gravity.RIGHT);
            flipP.setMargins(0, dp(18) + root.getPaddingTop(), dp(16), 0);
            page.addView(flipBox, flipP);
            flipBox.setContentDescription("翻转摄像头");
            final boolean[] flipping = {false}; final boolean[] flipped = {false};
            flipBox.setOnClickListener(v -> {
                // v79 翻转只转一下：绕竖轴翻半圈（180度）停在镜像面，再点翻回；
                // 动画中连点直接忽略，不重启不叠加（旧版360度整圈+按压过冲像转好几下）
                if (flipping[0]) return;
                flipping[0] = true; flipped[0] = !flipped[0];
                flip.setCameraDistance(dp(1400));
                flip.animate().rotationY(flipped[0] ? 180f : 0f).setDuration(460)
                    .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator())
                    .withEndAction(() -> flipping[0] = false).start();
                toast("已翻转摄像头（演示）");
            });
        }
        // 演示标注
        TextView note = tv("本地演示 · 需云后端真通话", 11, 0xFFFFFFFF, false); note.setTag("callChrome");
        note.setGravity(Gravity.CENTER);
        note.setBackground(round(0x33000000, 12));
        note.setPadding(dp(10), dp(5), dp(10), dp(5));
        FrameLayout.LayoutParams noteP = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        noteP.setMargins(0, dp(22) + root.getPaddingTop(), 0, 0);
        page.addView(note, noteP);
        // 中间头像+名字+三点+状态
        LinearLayout center = col(); center.setGravity(Gravity.CENTER_HORIZONTAL);
        View bigAvatar = avatar(peer, video ? 76 : 96);
        LinearLayout.LayoutParams avP = lp(dp(video ? 76 : 96), dp(video ? 76 : 96));
        avP.gravity = Gravity.CENTER_HORIZONTAL;
        bigAvatar.setLayoutParams(avP);
        center.addView(bigAvatar);
        TextView name = tv(displayName(peer), 22, 0xFFFFFFFF, true);
        name.setGravity(Gravity.CENTER); name.setPadding(0, dp(16), 0, 0);
        center.addView(name);
        LinearLayout dots = row(); dots.setGravity(Gravity.CENTER);
        dots.setPadding(0, dp(14), 0, 0);
        final View[] dotViews = new View[3];
        for (int i = 0; i < 3; i++) {
            View d = new View(this);
            GradientDrawable dg = new GradientDrawable(); dg.setShape(GradientDrawable.OVAL);
            dg.setColor(0xFFFFFFFF); d.setBackground(dg);
            LinearLayout.LayoutParams dP = lp(dp(8), dp(8)); dP.setMargins(dp(5), 0, dp(5), 0);
            d.setLayoutParams(dP); d.setAlpha(0.35f);
            dots.addView(d); dotViews[i] = d;
        }
        center.addView(dots);
        callStatusTv = tv("正在呼叫… 00:00", 14, 0xE6FFFFFF, false);
        callStatusTv.setGravity(Gravity.CENTER); callStatusTv.setPadding(0, dp(12), 0, 0);
        center.addView(callStatusTv);
        FrameLayout.LayoutParams centerP = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL);
        centerP.setMargins(0, dp(video ? 150 : 190) + root.getPaddingTop(), 0, 0);
        page.addView(center, centerP);
        // 底部控制区
        LinearLayout bottom = col(); bottom.setGravity(Gravity.CENTER_HORIZONTAL); bottom.setTag("callChrome");
        final boolean[] micOn = {true};
        final boolean[] speakerOn = {video};
        final boolean[] camOn = {true};
        if (video) {
            LinearLayout controls = row(); controls.setGravity(Gravity.CENTER);
            LinearLayout micBtn = callBtn("mic", "麦克风已开", true);
            LinearLayout spkBtn = callBtn("speaker", "扬声器已开", true);
            LinearLayout camBtn = callBtn("video", "摄像头已开", true);
            micBtn.setOnClickListener(v -> {
                micOn[0] = !micOn[0];
                setCallBtn(micBtn, micOn[0] ? "mic" : "micoff", micOn[0] ? "麦克风已开" : "麦克风已关", micOn[0]);
            });
            spkBtn.setOnClickListener(v -> {
                speakerOn[0] = !speakerOn[0];
                setCallBtn(spkBtn, speakerOn[0] ? "speaker" : "speakeroff", speakerOn[0] ? "扬声器已开" : "扬声器已关", speakerOn[0]);
            });
            camBtn.setOnClickListener(v -> {
                camOn[0] = !camOn[0];
                setCallBtn(camBtn, "video", camOn[0] ? "摄像头已开" : "摄像头已关", camOn[0]);
            });
            controls.addView(micBtn); controls.addView(spkBtn); controls.addView(camBtn);
            bottom.addView(controls);
            LinearLayout hangRow = row(); hangRow.setGravity(Gravity.CENTER);
            hangRow.setPadding(0, dp(26), 0, 0);
            View leftSpacer = new View(this); leftSpacer.setLayoutParams(lp(dp(96), 1));
            hangRow.addView(leftSpacer);
            hangRow.addView(hangBtn("挂断"));
            // v77 翻转已移右上角，底部只留等宽占位让挂断保持居中
            View rightSpacer = new View(this); rightSpacer.setLayoutParams(lp(dp(96), 1));
            hangRow.addView(rightSpacer);
            bottom.addView(hangRow);
        } else {
            LinearLayout controls = row(); controls.setGravity(Gravity.CENTER);
            LinearLayout micBtn = callBtn("mic", "麦克风已开", true);
            LinearLayout spkBtn = callBtn("speakeroff", "扬声器已关", false);
            micBtn.setOnClickListener(v -> {
                micOn[0] = !micOn[0];
                setCallBtn(micBtn, micOn[0] ? "mic" : "micoff", micOn[0] ? "麦克风已开" : "麦克风已关", micOn[0]);
            });
            spkBtn.setOnClickListener(v -> {
                speakerOn[0] = !speakerOn[0];
                setCallBtn(spkBtn, speakerOn[0] ? "speaker" : "speakeroff", speakerOn[0] ? "扬声器已开" : "扬声器已关", speakerOn[0]);
            });
            controls.addView(micBtn);
            controls.addView(hangBtn("取消"));
            controls.addView(spkBtn);
            bottom.addView(controls);
        }
        FrameLayout.LayoutParams bottomP = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottomP.setMargins(0, 0, 0, dp(54) + root.getPaddingBottom());
        page.addView(bottom, bottomP);
        callPage = page;
        pushCallPageFull(page);
        // v71 通话页第一帧就可见（旧版 alpha 0 起 + 360ms 淡入，点了像延迟半秒）：
        // 起始半透明深色立刻盖住聊天页，200ms 内到位，反应迅速不拖沓。
        page.setAlpha(1f); page.setScaleX(1f); page.setScaleY(1f); page.setTranslationY(dp(24));
        page.animate().translationY(0).setDuration(200)
            .setInterpolator(new android.view.animation.PathInterpolator(0.16f, 1f, 0.3f, 1f)).start();
        // 计时：全屏与小窗共用，最小化后继续走
        callTimer = new android.os.Handler();
        final int[] tickN = {0};
        callTick = new Runnable() {
            public void run() {
                if (!callActive) return;
                tickN[0]++;
                if (callStatusTv != null) callStatusTv.setText("正在呼叫… " + callTimeText());
                if (callMiniTv != null) callMiniTv.setText(callVideo ? callTimeText() : "等待接听\n" + callTimeText());
                for (int i = 0; i < dotViews.length; i++)
                    dotViews[i].setAlpha(tickN[0] % 3 == i ? 1f : 0.35f);
                callTimer.postDelayed(this, 1000);
            }
        };
        callTimer.postDelayed(callTick, 1000);
    }
    // v79 最小化/恢复按微信重做（真机视频逐帧根源）：
    // v78 整页 scaleX/scaleY 比例不一致（宽缩到0.19、高缩到0.10），头像文字
    // 被横向拉扁，途中是一块细长黑卡；结束同一帧又整帧跳成白色小窗，所以闪。
    // 新做法：一个变形容器真实改变宽高/位置（不做非等比缩放），通话页在容器
    // 内只做等比缩放+裁切，头像不变形；小窗层与通话页在同一轮廓内交叉淡化，
    // 结束时把已完全显形的小窗层原样摘下当小窗（恢复反向同理），没有任何一帧
    // 两块不同轮廓重叠、没有整帧跳变、零 elevation 无阴影无残影。
    // 小窗形状按微信：语音=白色小圆角竖卡（绿电话图标+等待接听+计时），
    // 视频=深色竖版小窗（头像+名字+计时），圆角10dp不是大圆角胶囊。
    void setCallChromeAlpha(View page, float a) {
        if (!(page instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) page;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if ("callChrome".equals(c.getTag())) c.setAlpha(a);
        }
    }
    void resetCallPageTransform(View page) {
        page.setAlpha(1f); page.setScaleX(1f); page.setScaleY(1f);
        page.setTranslationX(0); page.setTranslationY(0); page.setElevation(0);
        setCallChromeAlpha(page, 1f);
    }
    // 通话页/变形容器铺满整屏（含状态栏与系统导航区）：root 有上下 padding，
    // 普通 overlay 只占 padding 内侧，底部会露一条白色系统导航区（恢复结束
    // 高度一切换白条突然出现）。全屏参数用负上边距抵掉 padding，背景一路
    // 铺到屏幕底边，内容位置靠各自 margin 加回 padding 保持不变。
    FrameLayout.LayoutParams callFullParams() {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
            root.getWidth(), root.getHeight(), Gravity.TOP | Gravity.LEFT);
        p.setMargins(0, -root.getPaddingTop(), 0, 0);
        return p;
    }
    void pushCallPageFull(View page) {
        overlays.push(page); root.addView(page, callFullParams()); updateAuditFab();
    }
    void resetCallMiniTransform(View mini) {
        mini.setAlpha(1f); mini.setScaleX(1f); mini.setScaleY(1f);
        mini.setTranslationX(0); mini.setTranslationY(0); mini.setElevation(0);
        mini.setTranslationZ(0); // v95 进 morph 容器前清掉全局悬浮置顶层级
        setCallMiniBgScale(mini, 1f, 1f);
    }
    // 小窗底色层单独缩放填满变形轮廓，内容保持最终尺寸居中不变形。
    // v86 根源：旧版整个白色小窗固定最终尺寸居中嵌在深色 morph 框内，
    // 框比小窗大一圈，白卡像套了黑边/变色；恢复时黑框先胀大、白卡不动。
    void setCallMiniBgScale(View mini, float sx, float sy) {
        if (!(mini instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) mini;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if ("callMiniBg".equals(c.getTag())) {
                c.setPivotX(c.getWidth() / 2f); c.setPivotY(c.getHeight() / 2f);
                c.setScaleX(sx); c.setScaleY(sy);
            }
        }
    }
    int lerpColor(int a, int b, float f) {
        int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * f);
        int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * f);
        int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }
    FrameLayout buildCallMorph() {
        FrameLayout morph = new FrameLayout(this);
        morph.setElevation(0);
        // 容器背景与通话页同色渐变全程不透明：变形途中任何一帧轮廓内
        // 都被实色填满，不透出聊天页/白色输入栏（旧版容器透明+两层同时
        // 半透明，叠出灰色残影，恢复时底部还露出白色东西）。
        callMorphBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            callVideo ? new int[]{0xFF3A4A3E, 0xFF18211B} : new int[]{0xFF2B3440, 0xFF101418});
        morph.setBackground(callMorphBg);
        morph.setClipToOutline(true);
        morph.setOutlineProvider(new ViewOutlineProvider() {
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), callMorphRadiusPx);
            }
        });
        return morph;
    }
    View buildCallMini(int mx, int my, int miniW, int miniH) {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setClickable(true); wrap.setElevation(0);
        View bgView = new View(this); bgView.setTag("callMiniBg"); bgView.setElevation(0);
        wrap.addView(bgView, new FrameLayout.LayoutParams(miniW, miniH, Gravity.CENTER));
        LinearLayout mini = col(); mini.setGravity(Gravity.CENTER_HORIZONTAL);
        mini.setElevation(0);
        if (callVideo) {
            // v92 视频小窗按微信：就是一块视频画面窗——对方画面铺满整窗、
            // 圆角8、无名字无「等待接听」文字行（旧版头像+名字+状态三行
            // 像一张资料卡，不是微信的视频悬浮窗）。本地演示没有真画面，
            // 用对方头像照片铺满整窗示意画面；没照片时头像色铺满+大字居中。
            // 左下只留小计时（微信视频窗同样只有画面+计时）。
            GradientDrawable bg = grad(0xFF3A4A3E, 0xFF18211B, 8);
            bgView.setBackground(bg);
            callMiniBgColors = new int[]{0xFF3A4A3E, 0xFF18211B};
            String peer = callPeer == null ? "" : callPeer;
            String avatarPath = "";
            if (db != null && !peer.isEmpty()) {
                String[] prof = db.profile(peer);
                avatarPath = prof.length > 5 ? prof[5] : "";
            }
            if (!avatarPath.isEmpty() && new java.io.File(avatarPath).exists()) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Bitmap bm = cachedBitmap(avatarPath, dp(160));
                if (bm != null) iv.setImageBitmap(bm);
                iv.setOutlineProvider(new ViewOutlineProvider() {
                    public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(8));
                    }
                });
                iv.setClipToOutline(true);
                wrap.addView(iv, new FrameLayout.LayoutParams(miniW, miniH, Gravity.CENTER));
            } else {
                int[] cs = {0xFF7FB069, 0xFF6C9BC5, 0xFFF2C14E, 0xFFE08E79, 0xFF9B8EC4};
                GradientDrawable full = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{cs[Math.abs(peer.hashCode()) % cs.length], 0xFF18211B});
                full.setCornerRadius(dp(8));
                bgView.setBackground(full);
                callMiniBgColors = new int[]{cs[Math.abs(peer.hashCode()) % cs.length], 0xFF18211B};
                TextView letter = tv(peer.isEmpty() ? "?" : peer.substring(0, 1), 34, 0xFFFFFFFF, true);
                letter.setGravity(Gravity.CENTER);
                wrap.addView(letter, new FrameLayout.LayoutParams(miniW, miniH, Gravity.CENTER));
            }
            callMiniTv = tv(callTimeText(), 10, 0xFFFFFFFF, false);
            callMiniTv.setGravity(Gravity.LEFT);
            callMiniTv.setPadding(dp(7), 0, 0, dp(6));
            callMiniTv.setShadowLayer(dp(2), 0, dp(1), 0x99000000);
            wrap.addView(callMiniTv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.LEFT));
            FrameLayout.LayoutParams miniP2 = new FrameLayout.LayoutParams(miniW, miniH, Gravity.TOP | Gravity.LEFT);
            miniP2.setMargins(mx, my, 0, 0);
            wrap.setLayoutParams(miniP2);
            return wrap;
        } else {
            bgView.setBackground(roundStroke(0xFFFFFFFF, 0xFFE5E5E5, 8));
            callMiniBgColors = new int[]{0xFFFFFFFF, 0xFFFFFFFF};
            mini.setPadding(dp(4), dp(10), dp(4), dp(6));
            IconView ic = new IconView(this, "phonefill", 0xFF07C160);
            LinearLayout.LayoutParams icP = lp(dp(28), dp(28)); icP.gravity = Gravity.CENTER_HORIZONTAL;
            ic.setLayoutParams(icP); mini.addView(ic);
            callMiniTv = tv("等待接听\n" + callTimeText(), 10, 0xFF07C160, false);
        }
        callMiniTv.setGravity(Gravity.CENTER); callMiniTv.setPadding(0, dp(4), 0, 0);
        callMiniTv.setLineSpacing(dp(1), 1f);
        mini.addView(callMiniTv);
        wrap.addView(mini, new FrameLayout.LayoutParams(miniW, miniH, Gravity.CENTER));
        FrameLayout.LayoutParams miniP = new FrameLayout.LayoutParams(miniW, miniH, Gravity.TOP | Gravity.LEFT);
        miniP.setMargins(mx, my, 0, 0);
        wrap.setLayoutParams(miniP);
        return wrap;
    }
    int[] callMiniBounds() {
        int rootW = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int rootH = (root.getHeight() > 0 ? root.getHeight() : getResources().getDisplayMetrics().heightPixels)
            - root.getPaddingTop() - root.getPaddingBottom();
        // 微信小窗尺寸：语音白卡约64x80dp，视频竖窗约84x112dp（3:4），不再是细长黑条
        int miniW = dp(callVideo ? 84 : 64), miniH = dp(callVideo ? 112 : 80);
        int mx = callMiniX >= 0 ? callMiniX : dp(12);
        int my = callMiniY >= 0 ? callMiniY : (int) (rootH * 0.42f);
        mx = Math.max(dp(8), Math.min(rootW - miniW - dp(8), mx));
        my = Math.max(dp(36), Math.min(rootH - miniH - dp(36), my));
        return new int[]{mx, my, miniW, miniH};
    }
    // v84 变形驱动重做（真机视频逐帧根源）：
    // v79 每帧改容器 LayoutParams 宽高/边距，触发整棵子树重新布局，小窗层
    // MATCH_PARENT 跟着每帧重排内容，帧率被布局吃掉所以卡；交叉淡化又让
    // 通话页与白色小窗同时半透明，叠在聊天页上就是一团灰色残影（视频里
    // 收缩/恢复中段的灰卡），恢复时容器透明区还露出底部白色输入栏。
    // 新做法全程只改 transform（缩放/平移/透明度），不碰布局：
    // 容器固定整屏大小，非等比缩放成当前轮廓；通话页在容器内反向补偿
    // scaleY，视觉上始终等比不变形；小窗层固定最终尺寸反向补偿缩放，
    // 视觉上始终是最终大小、居中在轮廓内，内容不重排。容器背景实色，
    // 底层永远不透明、只淡上层，任何一帧都不透底、不闪、无残影。
    void runCallMorph(final FrameLayout morph, final View page, final View miniLayer,
                      final int fromX, final int fromY, final int fromW, final int fromH,
                      final int toX, final int toY, final int toW, final int toH,
                      final int pageW, final int pageH, final boolean minimizing,
                      final Runnable onDone) {
        final int[] b = callMiniBounds();
        final int miniW = b[2], miniH = b[3];
        final float sEnd = miniW / (float) pageW;
        final float avatarCy = root.getPaddingTop() + dp(callVideo ? 188 : 238);
        final float tyEnd = miniH / 2f - avatarCy * sEnd;
        final float fullY = -root.getPaddingTop();
        morph.setPivotX(0f); morph.setPivotY(0f);
        page.setPivotX(0f); page.setPivotY(0f);
        miniLayer.setPivotX(0f); miniLayer.setPivotY(0f);
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        callTransitionAnim = anim;
        // 硬件层加速：变形全程只改 transform，整棵子树缓存成一层跟着缩放，
        // 不逐帧重绘头像/文字，丝滑无延迟无闪动；结束摘层恢复。
        morph.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        anim.setDuration(300);
        // 微信式：快起慢收，一下缩到位，不拖尾不回弹
        anim.setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f));
        anim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            float g = minimizing ? f : 1f - f; // g=0全屏 g=1小窗
            float rx = fromX + (toX - fromX) * f;
            float ry = fromY + (toY - fromY) * f;
            // 尺寸线性插值（曲线已做快起慢收）：v86 对数插值让轮廓长时间
            // 停在细长黑条、后段又猛收，就是视频里动画奇怪不自然的根源。
            float rw = fromW + (toW - fromW) * f;
            float rh = fromH + (toH - fromH) * f;
            float msx = rw / pageW, msy = rh / pageH;
            morph.setScaleX(msx); morph.setScaleY(msy);
            morph.setTranslationX(rx); morph.setTranslationY(ry - fullY);
            callMorphRadiusPx = dp(8) * g / (float) Math.sqrt(msx * msy);
            morph.invalidateOutline();
            // 通话页反向补偿：视觉等比缩放，头像文字不变形
            page.setScaleX(1f); page.setScaleY(msx / msy);
            page.setTranslationX(0); page.setTranslationY(tyEnd * g / msy);
            // v93 按微信彻底重做（真机视频逐帧根源）：旧版小窗内容恒最终
            // 尺寸（语音平方根缩放）居中嵌在大轮廓里、底色层单独拉满轮廓，
            // 再两层同时半透明交叉淡化，途中就是一大块灰/金板、中间缩着
            // 小卡小字（视频恢复/最小化中段的黑框金板帧），不是微信。
            // 微信的做法是同一个窗口连续缩放：小窗内容与通话页一样按轮廓
            // 宽度等比缩放（宽填满轮廓、高按比例居中裁切），图标/文字/画面
            // 随轮廓一起连续变大变小；小窗层全程不透明垫在下面，通话页在
            // 上面中段淡出/淡入，任何一帧没有半透明小卡叠深色板。轮廓底色
            // 随同一交叉进度由通话页深色过渡到小窗底色（语音白/视频画面色），
            // 轮廓内上下露出的部分与小窗同色，整块就是一张连续变形的卡。
            miniLayer.setScaleX(pageW / (float) miniW);
            miniLayer.setScaleY((rw / miniW) / msy);
            miniLayer.setTranslationX(0);
            miniLayer.setTranslationY(((rh - miniH * rw / miniW) / 2f) / msy);
            setCallMiniBgScale(miniLayer, 1f, 1f); // 底色随内容等比，不再单独拉满
            float cross = Math.max(0f, Math.min(1f, (g - 0.35f) / 0.3f));
            cross = cross * cross * (3f - 2f * cross); // smoothstep，无硬起停
            if (callMorphBg != null && callMiniBgColors != null) {
                int[] pc = callVideo ? new int[]{0xFF3A4A3E, 0xFF18211B}
                                     : new int[]{0xFF2B3440, 0xFF101418};
                callMorphBg.setColors(new int[]{
                    lerpColor(pc[0], callMiniBgColors[0], cross),
                    lerpColor(pc[1], callMiniBgColors[1], cross)});
            }
            page.setAlpha(1f - cross);
            miniLayer.setAlpha(1f);
            setCallChromeAlpha(page, minimizing
                ? Math.max(0f, 1f - f / 0.25f)
                : Math.max(0f, Math.min(1f, (f - 0.7f) / 0.3f)));
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                morph.setLayerType(View.LAYER_TYPE_NONE, null);
                if (callTransitionAnim == anim) callTransitionAnim = null;
                if (!callActive) return; // 已挂断，endCall 已清理，不复活
                onDone.run();
            }
        });
        anim.start();
    }
    void minimizeCall() {
        if (!callActive || callPage == null || callMini != null || callTransitioning) return;
        callTransitioning = true;
        final View page = callPage;
        overlays.remove(page);
        updateAuditFab();
        final int[] b = callMiniBounds();
        final int mx = b[0], my = b[1], miniW = b[2], miniH = b[3];
        final int pageW = root.getWidth(), pageH = root.getHeight();
        page.animate().cancel();
        resetCallPageTransform(page);
        final FrameLayout morph = buildCallMorph();
        callMorph = morph; callMorphRadiusPx = 0f;
        root.removeView(page);
        final View miniLayer = buildCallMini(mx, my, miniW, miniH);
        miniLayer.setAlpha(1f); // v93 小窗垫底全程不透明，通话页在上淡出
        morph.addView(miniLayer, new FrameLayout.LayoutParams(miniW, miniH, Gravity.TOP | Gravity.LEFT));
        morph.addView(page, new FrameLayout.LayoutParams(pageW, pageH, Gravity.TOP | Gravity.LEFT));
        root.addView(morph, callFullParams());
        runCallMorph(morph, page, miniLayer, 0, -root.getPaddingTop(), pageW, pageH, mx, my, miniW, miniH,
            pageW, pageH, true, () -> {
                // 小窗层已完全显形且视觉位置/尺寸与最终小窗一致，原样摘下零跳变
                morph.removeView(miniLayer);
                morph.removeView(page);
                root.removeView(morph);
                if (callMorph == morph) callMorph = null;
                resetCallPageTransform(page);
                resetCallMiniTransform(miniLayer);
                FrameLayout.LayoutParams miniP = new FrameLayout.LayoutParams(miniW, miniH, Gravity.TOP | Gravity.LEFT);
                miniP.setMargins(mx, my, 0, 0);
                miniLayer.setLayoutParams(miniP);
                callMini = miniLayer;
                root.addView(miniLayer);
                bringCallFloatingToFront(); // v95 小窗独立悬浮置顶，进任何页面都在最上层
                callTransitioning = false;
                attachCallMiniTouch(miniLayer);
            });
    }
    void attachCallMiniTouch(View mini) {
        final float[] down = new float[4];
        final boolean[] moved = {false};
        mini.setOnTouchListener((v, e) -> {
            if (callTransitioning) return true;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.animate().cancel();
                    down[0] = e.getRawX(); down[1] = e.getRawY();
                    down[2] = v.getTranslationX(); down[3] = v.getTranslationY();
                    moved[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - down[0], dy = e.getRawY() - down[1];
                    if (Math.abs(dx) > dp(9) || Math.abs(dy) > dp(9)) moved[0] = true;
                    if (moved[0]) {
                        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
                        int rootW = root.getWidth();
                        int rootH = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
                        float tx = down[2] + dx, ty = down[3] + dy;
                        tx = Math.max(dp(8) - p.leftMargin, Math.min(rootW - v.getWidth() - dp(8) - p.leftMargin, tx));
                        ty = Math.max(dp(36) - p.topMargin, Math.min(rootH - v.getHeight() - dp(36) - p.topMargin, ty));
                        v.setTranslationX(tx); v.setTranslationY(ty);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (!moved[0] && e.getActionMasked() == MotionEvent.ACTION_UP) {
                        v.animate().cancel(); v.setScaleX(1f); v.setScaleY(1f);
                        restoreCall();
                    } else {
                        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
                        int rootW = root.getWidth();
                        float curX = p.leftMargin + v.getTranslationX();
                        float targetX = curX + v.getWidth() / 2f < rootW / 2f
                            ? dp(12) : rootW - v.getWidth() - dp(12);
                        callMiniX = (int) targetX;
                        callMiniY = (int) (p.topMargin + v.getTranslationY());
                        v.animate().translationX(targetX - p.leftMargin)
                            .setDuration(250)
                            .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                            .start();
                    }
                    return true;
                }
            }
            return true;
        });
    }
    void restoreCall() {
        if (!callActive || callPage == null || callTransitioning) return;
        if (overlays.contains(callPage)) return;
        callTransitioning = true;
        final View page = callPage;
        final View mini = callMini;
        int[] b = callMiniBounds();
        int mx = b[0], my = b[1];
        if (mini != null) {
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) mini.getLayoutParams();
            mx = (int) (p.leftMargin + mini.getTranslationX());
            my = (int) (p.topMargin + mini.getTranslationY());
            callMiniX = mx; callMiniY = my;
            mini.animate().cancel();
            resetCallMiniTransform(mini);
        }
        final int fmx = mx, fmy = my, miniW = b[2], miniH = b[3];
        final int pageW = root.getWidth(), pageH = root.getHeight();
        final FrameLayout morph = buildCallMorph();
        callMorph = morph; callMorphRadiusPx = dp(8) / (miniW / (float) pageW);
        // v92 恢复首帧 morph 底色保持通话页深色（与视频一样）：首帧小窗层
        // 不透明填满轮廓，底色露不出来；交叉淡化时深色底与通话页同色，
        // 不再整块由白变深闪一下。
        final View miniLayer = mini != null ? mini : buildCallMini(fmx, fmy, miniW, miniH);
        if (mini != null) root.removeView(mini);
        // 恢复时小窗层在下、通话页在上淡入；底层小窗全程不透明，
        // 容器实色背景填满轮廓，底部不再露出白色输入栏/白条。
        miniLayer.setAlpha(1f);
        morph.addView(miniLayer, new FrameLayout.LayoutParams(miniW, miniH, Gravity.TOP | Gravity.LEFT));
        page.setAlpha(0f);
        setCallChromeAlpha(page, 0f);
        morph.addView(page, new FrameLayout.LayoutParams(pageW, pageH, Gravity.TOP | Gravity.LEFT));
        root.addView(morph, callFullParams());
        // 首帧先摆到小窗态（变换与 runCallMorph 的 f=0 一致），不闪全屏
        float msx = miniW / (float) pageW, msy = miniH / (float) pageH;
        morph.setPivotX(0f); morph.setPivotY(0f);
        morph.setScaleX(msx); morph.setScaleY(msy);
        morph.setTranslationX(fmx); morph.setTranslationY(fmy + root.getPaddingTop());
        float sEnd = miniW / (float) pageW;
        float avatarCy = root.getPaddingTop() + dp(callVideo ? 188 : 238);
        page.setPivotX(0f); page.setPivotY(0f);
        page.setScaleX(1f); page.setScaleY(msx / msy);
        page.setTranslationX(0);
        page.setTranslationY((miniH / 2f - avatarCy * sEnd) / msy);
        miniLayer.setPivotX(0f); miniLayer.setPivotY(0f);
        miniLayer.setScaleX(1f / msx); miniLayer.setScaleY(1f / msy);
        miniLayer.setTranslationX(0); miniLayer.setTranslationY(0);
        runCallMorph(morph, page, miniLayer, fmx, fmy, miniW, miniH, 0, -root.getPaddingTop(), pageW, pageH,
            pageW, pageH, false, () -> {
                morph.removeView(page);
                morph.removeView(miniLayer);
                root.removeView(morph);
                if (callMorph == morph) callMorph = null;
                if (callMini == miniLayer) { callMini = null; callMiniTv = null; }
                resetCallPageTransform(page);
                resetCallMiniTransform(miniLayer);
                pushCallPageFull(page);
                callTransitioning = false;
            });
    }
    void endCall() {
        if (!callActive) return;
        String peer = callPeer; boolean video = callVideo;
        callActive = false; callTransitioning = false;
        if (callTransitionAnim != null) { callTransitionAnim.cancel(); callTransitionAnim = null; }
        callMorphRadiusPx = 0f;
        if (callPage != null) { callPage.animate().cancel(); resetCallPageTransform(callPage); }
        if (callMini != null) callMini.animate().cancel();
        if (callTimer != null && callTick != null) callTimer.removeCallbacks(callTick);
        callTimer = null; callTick = null;
        if (callMini != null) { if (callMini.getParent() instanceof ViewGroup) ((ViewGroup) callMini.getParent()).removeView(callMini); callMini = null; callMiniTv = null; }
        if (callMorph != null) { root.removeView(callMorph); callMorph = null; }
        if (callPage != null) { overlays.remove(callPage); if (callPage.getParent() instanceof ViewGroup) ((ViewGroup) callPage.getParent()).removeView(callPage); callPage = null; }
        callStatusTv = null; callPeer = null;
        db.addMessage(me(), peer, "已取消", true, "call", video ? "video" : "voice", 0);
        // 回到聊天页并刷新出通话卡片
        if (!overlays.isEmpty()) popOverlay();
        showChat(peer);
    }

    // 点语音气泡播放（v67 苹果审美 + 响应迅速）：
    // 按下同帧气泡轻缩反馈（不等抬手）；抬手点击同帧声波开始平滑流动，
    // 音频 prepareAsync 后台准备不堵主线程（旧版同步 prepare 卡住动画帧、像延迟），
    // 准备好立刻出声。声波三道弧连续正弦明暗（无逐格跳变、无图标脉冲放大），
    // 气泡回弹用先快后缓曲线无过冲弹跳；停止/播完平滑复位不硬切。
    // 私信与留言气泡同款；再点同一条停下，点另一条先停上一条。
    void bindVoiceBubble(View bubble, String path, IconView wave) {
        bubble.setOnClickListener(v -> playVoice(path, wave, bubble));
        // 私信微信语音（wxvoice*）：按下不缩放，靠气泡 pressed 变深（调用处递归挂触摸）；
        // 其余声波保留轻缩反馈。
        if (wave.type.startsWith("wxvoice")) return;
        bubble.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    // 按下立刻反馈：轻缩 0.97，90ms 先快后缓，不等点击判定
                    v.animate().cancel();
                    v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90)
                        .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
                    break;
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                    v.animate().cancel();
                    v.animate().scaleX(1f).scaleY(1f).setDuration(240)
                        .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
                    break;
            }
            return false; // 不消费：点击/长按照常
        });
    }
    void stopVoiceAnim() {
        if (voicePlayTick != null) { voicePlayHandler.removeCallbacks(voicePlayTick); voicePlayTick = null; }
        if (playingWave != null) {
            IconView w = playingWave;
            w.voicePhase = -1f; w.voiceStep = -1; w.invalidate();
            w.animate().cancel(); w.setScaleX(1f); w.setScaleY(1f);
            if (w.type.startsWith("wxvoice")) {
                // 微信式：停下/播完立刻回到三道全显，不淡回
                w.setAlpha(1f);
            } else {
                // 其余声波平滑淡回静止全亮，不硬切
                w.setAlpha(0.55f);
                w.animate().alpha(1f).setDuration(220)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
            }
        }
        if (playingBubble != null) {
            View bb = playingBubble;
            bb.animate().cancel();
            bb.animate().scaleX(1f).scaleY(1f).setDuration(200)
                .setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
        }
        playingWave = null; playingBubble = null; playingVoicePath = null;
    }
    void playVoice(String path, IconView wave, View bubble) {
        // 再点正在播（或正在准备）的同一条：立刻停下
        if (voicePlayer != null && wave == playingWave) {
            try { voicePlayer.stop(); } catch (Exception ignored) {}
            voicePlayer.release(); voicePlayer = null; stopVoiceAnim(); return;
        }
        try {
            if (voicePlayer != null) { try { voicePlayer.stop(); } catch (Exception ignored) {} voicePlayer.release(); voicePlayer = null; }
            stopVoiceAnim();
            // 动画同帧先行：不等音频准备，点下去立刻看得见在播
            playingWave = wave; playingBubble = bubble; playingVoicePath = path;
            wave.animate().cancel(); wave.setAlpha(1f);
            if (wave.type.startsWith("wxvoice")) {
                // 微信点播动画：三道弧逐道出现（小->中->大）循环，每步约300ms硬切换；
                // 点击同帧先出第一道，不等音频准备，反应迅速。
                final int[] step = {0};
                wave.voiceStep = 0; wave.invalidate();
                voicePlayTick = new Runnable() {
                    public void run() {
                        if (playingWave != wave) return;
                        step[0] = (step[0] + 1) % 3;
                        wave.voiceStep = step[0];
                        wave.invalidate();
                        voicePlayHandler.postDelayed(this, 300);
                    }
                };
                voicePlayHandler.postDelayed(voicePlayTick, 300);
            } else {
                final long t0 = android.os.SystemClock.uptimeMillis();
                voicePlayTick = new Runnable() {
                    public void run() {
                        if (playingWave != wave) return;
                        // 其余声波约 0.95 秒一轮的平滑流动，逐帧推进相位
                        wave.voicePhase = ((android.os.SystemClock.uptimeMillis() - t0) % 950L) / 950f;
                        wave.invalidate();
                        voicePlayHandler.postDelayed(this, 16);
                    }
                };
                voicePlayTick.run();
            }
            android.media.MediaPlayer mp = new android.media.MediaPlayer();
            voicePlayer = mp;
            mp.setAudioAttributes(new android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build());
            mp.setDataSource(path);
            mp.setOnPreparedListener(p -> {
                // 准备期间已被停下/切到另一条：不出声
                if (voicePlayer == p && playingWave == wave) p.start();
            });
            mp.setOnCompletionListener(p -> {
                p.release(); if (voicePlayer == p) voicePlayer = null;
                if (playingWave == wave) stopVoiceAnim();
            });
            mp.setOnErrorListener((p, what, extra) -> {
                p.release(); if (voicePlayer == p) voicePlayer = null;
                if (playingWave == wave) { toast("这条语音播不了"); stopVoiceAnim(); }
                return true;
            });
            mp.prepareAsync(); // 后台准备，主线程动画不卡；本地文件准备好立刻出声
        } catch (Exception e) {
            toast("这条语音播不了");
            if (voicePlayer != null) { try { voicePlayer.release(); } catch (Exception ignored) {} voicePlayer = null; }
            stopVoiceAnim();
        }
    }

    // 聊天信息页（右上角三个点）：对方主页、查找记录、免打扰/置顶/提醒、聊天背景、清空、拉黑、举报
    void showChatInfo(String peer) {
        if (isGroupPeer(peer)) { showGroupInfo(peer); return; }
        LinearLayout page = col(); page.setBackgroundColor(BG);
        page.addView(topBar("聊天信息", null));
        LinearLayout body = col(); body.setPadding(dp(14), dp(12), dp(14), dp(24));
        LinearLayout head = row();
        pressableInfoCard(head); head.setPadding(dp(16), dp(14), dp(16), dp(14));
        head.addView(avatar(peer, 52));
        LinearLayout cc = col(); cc.setPadding(dp(12), 0, dp(8), 0);
        cc.addView(tv(displayName(peer), 16, INK, true));
        TextView sub = tv(displayName(peer).equals(peer) ? "点这里看对方主页" : "昵称：" + peer + " · 点这里看对方主页", 13, SUB, false);
        sub.setSingleLine(true); sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, dp(3), 0, 0); cc.addView(sub);
        String peerPhone = phoneOf(peer);
        if (!peerPhone.isEmpty()) {
            LinearLayout phoneRow = phoneLine(peerPhone);
            phoneRow.setPadding(0, dp(3), 0, 0); cc.addView(phoneRow);
        }
        LinearLayout.LayoutParams ccP = lp(0, -2); ccP.weight = 1; cc.setLayoutParams(ccP);
        head.addView(cc);
        head.addView(tv("›", 15, SUB, false));
        head.setOnClickListener(v -> showProfile(peer));
        body.addView(head);
        // 查找聊天记录
        LinearLayout searchRow = row();
        pressableInfoCard(searchRow); searchRow.setPadding(dp(16), dp(15), dp(16), dp(15));
        LinearLayout.LayoutParams srP = lp(-1, -2); srP.setMargins(0, dp(8), 0, 0); searchRow.setLayoutParams(srP);
        TextView srLab = tv("查找聊天记录", 15, INK, false);
        LinearLayout.LayoutParams srLabP = lp(0, -2); srLabP.weight = 1; srLab.setLayoutParams(srLabP);
        searchRow.addView(srLab); searchRow.addView(tv("›", 15, SUB, false));
        searchRow.setOnClickListener(v -> showChatSearch(peer));
        body.addView(searchRow);
        // 开关组
        LinearLayout switchBox = col();
        infoCard(switchBox); switchBox.setPadding(dp(16), dp(2), dp(16), dp(2));
        LinearLayout.LayoutParams sbP = lp(-1, -2); sbP.setMargins(0, dp(8), 0, 0); switchBox.setLayoutParams(sbP);
        String[][] switches = {{"消息免打扰", "mute"}, {"置顶聊天", "pin"}, {"提醒", "remind"}};
        for (int i = 0; i < switches.length; i++) {
            LinearLayout line = row(); line.setPadding(0, dp(10), 0, dp(10));
            TextView lab = tv(switches[i][0], 15, INK, false);
            LinearLayout.LayoutParams labP = lp(0, -2); labP.weight = 1; lab.setLayoutParams(labP);
            line.addView(lab);
            String key = acctKey("chat_" + switches[i][1] + "_", peer);
            View sw = iosSwitch(prefs.getBoolean(key, switches[i][1].equals("remind")),
                checked -> prefs.edit().putBoolean(key, checked).apply());
            line.addView(sw);
            switchBox.addView(line);
            if (i < switches.length - 1) {
                View div = new View(this); div.setBackgroundColor(0xFFEEF2EE);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(2), 0, dp(2), 0); div.setLayoutParams(divP);
                switchBox.addView(div);
            }
        }
        body.addView(switchBox);
        // 聊天背景
        LinearLayout bgBox = col();
        infoCard(bgBox); bgBox.setPadding(dp(16), dp(14), dp(16), dp(16));
        LinearLayout.LayoutParams bgP = lp(-1, -2); bgP.setMargins(0, dp(8), 0, 0); bgBox.setLayoutParams(bgP);
        bgBox.addView(tv("聊天背景", 15, INK, false));
        LinearLayout swatches = row(); swatches.setPadding(0, dp(12), 0, 0);
        int[] bgColors = {0xFFEFF2EF, 0xFFFFFFFF, 0xFFE3F2E8, 0xFFFDECEC, 0xFFE8EEF7, 0xFFFFF4DE};
        final int[] selectedBg = {prefs.getInt(acctKey("chatbg_", peer), 0xFFEFF2EF)};
        final java.util.List<View> dots = new ArrayList<>();
        final java.util.List<TextView> checks = new ArrayList<>();
        final Runnable[] paintSwatches = new Runnable[1];
        paintSwatches[0] = () -> {
            for (int i = 0; i < dots.size(); i++) {
                boolean sel = bgColors[i] == selectedBg[0];
                GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(bgColors[i]);
                g.setStroke(Math.max(1, Math.round((sel ? 2f : 0.8f) * getResources().getDisplayMetrics().density)),
                    sel ? GREEN : 0xFFD5DFD5);
                dots.get(i).setBackground(g);
                checks.get(i).setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
            }
        };
        for (int c : bgColors) {
            FrameLayout dotBox = new FrameLayout(this);
            View dot = new View(this);
            dotBox.addView(dot, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
            TextView check = tv("✓", 15, GREEN, true); check.setGravity(Gravity.CENTER);
            dotBox.addView(check, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
            dots.add(dot); checks.add(check);
            LinearLayout.LayoutParams dotP = lp(0, dp(40)); dotP.weight = 1; dotBox.setLayoutParams(dotP);
            dotBox.setOnClickListener(v -> {
                selectedBg[0] = c;
                prefs.edit().putInt(acctKey("chatbg_", peer), c).apply();
                paintSwatches[0].run(); toast("聊天背景已换"); bounce(dotBox);
            });
            swatches.addView(dotBox);
        }
        paintSwatches[0].run();
        bgBox.addView(swatches);
        body.addView(bgBox);
        // 清空 / 拉黑 / 举报
        String[][] actions = {{"清空聊天记录", "clear"}, {"拉黑", "block"}, {"举报", "report"}};
        for (String[] a : actions) {
            LinearLayout line = row();
            pressableInfoCard(line); line.setPadding(dp(16), dp(15), dp(16), dp(15));
            LinearLayout.LayoutParams lpA = lp(-1, -2); lpA.setMargins(0, dp(8), 0, 0); line.setLayoutParams(lpA);
            boolean blocked = prefs.getBoolean(acctKey("blocked_", peer), false);
            String label = a[1].equals("block") && blocked ? "解除拉黑" : a[0];
            TextView lab = tv(label, 15, a[1].equals("clear") ? INK : RED, false);
            LinearLayout.LayoutParams labP = lp(0, -2); labP.weight = 1; lab.setLayoutParams(labP);
            line.addView(lab); line.addView(tv("›", 15, SUB, false));
            line.setOnClickListener(v -> {
                if (a[1].equals("clear")) {
                    showWeChatSheet(null, "和" + peer + "的聊天记录会全部删掉，删掉后不能恢复。",
                        new String[]{"清空聊天记录"}, new boolean[]{true},
                        new Runnable[]{() -> { db.clearMessages(me(), peer); toast("已清空"); popOverlay(); popOverlay(); showChat(peer); }});
                } else if (a[1].equals("block")) {
                    showBlacklistDialog(peer, () -> {
                        boolean nowBlocked = prefs.getBoolean(acctKey("blocked_", peer), false);
                        lab.setText(nowBlocked ? "解除拉黑" : "拉黑"); lab.setTextColor(RED);
                    });
                } else {
                    showReportSheet(peer, reason -> { db.reportUser(peer, reason, me()); toast("已举报，管理员会处理"); });
                }
            });
            body.addView(line);
        }
        // 底下删除聊天（微信式红色按钮，二次确认，删完回消息列表）
        TextView delChat = tv("删除聊天", 16, 0xFFFA5151, false);
        delChat.setGravity(Gravity.CENTER);
        pressableInfoCard(delChat);
        delChat.setPadding(dp(16), dp(15), dp(16), dp(15));
        LinearLayout.LayoutParams delP = lp(-1, -2); delP.setMargins(0, dp(8), 0, 0); delChat.setLayoutParams(delP);
        delChat.setOnClickListener(v -> showWeChatSheet(null,
            "删除后，和" + peer + "的聊天记录将被清空，该聊天也会从消息列表移除。",
            new String[]{"删除聊天"}, new boolean[]{true},
            new Runnable[]{() -> {
                // 同长按删除该聊天：只清记录+隐藏，不删好友、不动关注/备注/聊天设置
                db.clearMessages(me(), peer);
                prefs.edit().putBoolean(acctKey("deleted_chat_", peer), true)
                    .remove(acctKey("unread_chat_", peer)).remove(acctKey("unread_count_", peer)).remove(acctKey("hidden_chat_", peer)).apply();
                toast("已删除该聊天，好友还在");
                popOverlay(); popOverlay();
                invalidateTabs(3); tab = 3; showTab(3);
            }}));
        body.addView(delChat);
        ScrollView sv = scroll(body);
        sv.setLayoutParams(lp(-1, 0)); ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        page.addView(sv);
        pushOverlay(page);
    }

    // ---- v103 群聊（微信式）----
    String randomGroupCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        java.util.Random r = new java.util.Random();
        for (int t = 0; t < 50; t++) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 6; i++) b.append(chars.charAt(r.nextInt(chars.length())));
            if (db.groupByCode(b.toString()) == null) return b.toString();
        }
        return "G" + (System.currentTimeMillis() % 100000);
    }
    void openGroupChat(String code) {
        invalidateTabs(3);
        showChat(groupKey(code));
    }
    void showCreateGroupSheet() {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20)); sheet.setClipToOutline(true);
        sheet.setPadding(dp(18), dp(12), dp(18), dp(24));
        View grab = new View(this); grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(12));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        sheet.addView(tv("建群", 18, INK, true));
        TextView sub = tv("建好后把群代码发给朋友，他们输入相同代码就能进入这个群聊", 13, SUB, false);
        sub.setPadding(0, dp(6), 0, dp(14)); sub.setLineSpacing(dp(2), 1f); sheet.addView(sub);
        EditText nameIn = input("群聊名称，如：宿舍四人", false);
        sheet.addView(nameIn);
        EditText codeIn = input("群代码（留空自动生成）", false);
        LinearLayout.LayoutParams codeP = lp(-1, -2); codeP.setMargins(0, dp(10), 0, 0); codeIn.setLayoutParams(codeP);
        sheet.addView(codeIn);
        TextView tip = tv("代码 4-20 位，只能用字母、数字、- 和 _，不分大小写", 12, SUB, false);
        tip.setPadding(0, dp(8), 0, dp(14)); sheet.addView(tip);
        final Runnable[] closer = new Runnable[1];
        TextView create = primaryBtn("创建群聊");
        create.setOnClickListener(v -> {
            String name = nameIn.getText().toString().trim();
            if (name.isEmpty()) name = "群聊";
            if (name.length() > 20) { toast("群聊名称最多 20 个字"); return; }
            String codeInput = normalizeGroupCode(codeIn.getText().toString());
            final String code = codeInput.isEmpty() ? randomGroupCode() : codeInput;
            if (!validGroupCode(code)) { toast("群代码要 4-20 位字母、数字、- 或 _"); return; }
            Group exist = db.groupByCode(code);
            if (exist != null) {
                boolean already = db.isGroupMember(code, me());
                if (!already) {
                    db.addGroupMember(code, me());
                    db.addMessage(me(), groupKey(code), me() + "加入了群聊", true, "system", "", 0);
                }
                toast(already ? "你已经在这个群里了" : "这个代码已有群聊，已加入");
                if (closer[0] != null) closer[0].run();
                new android.os.Handler().postDelayed(() -> openGroupChat(code), 260);
                return;
            }
            db.createGroup(code, name, me());
            db.addMessage(me(), groupKey(code), me() + "创建了群聊，群代码 " + code, true, "system", "", 0);
            toast("群聊已创建，代码 " + code);
            if (closer[0] != null) closer[0].run();
            new android.os.Handler().postDelayed(() -> openGroupChat(code), 260);
        });
        sheet.addView(create);
        TextView cancel = tv("取消", 15, SUB, false);
        cancel.setGravity(Gravity.CENTER); cancel.setPadding(0, dp(14), 0, dp(2));
        cancel.setOnClickListener(v -> { if (closer[0] != null) closer[0].run(); });
        sheet.addView(cancel);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
        nameIn.postDelayed(() -> { nameIn.requestFocus(); showKeyboard(nameIn); }, 320);
    }
    void showJoinGroupSheet() {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20)); sheet.setClipToOutline(true);
        sheet.setPadding(dp(18), dp(12), dp(18), dp(24));
        View grab = new View(this); grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(12));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        sheet.addView(tv("输入代码进群聊", 18, INK, true));
        TextView sub = tv("输入和朋友相同的代码，就能进入同一个群聊", 13, SUB, false);
        sub.setPadding(0, dp(6), 0, dp(14)); sheet.addView(sub);
        EditText codeIn = input("输入群代码", false);
        codeIn.setGravity(Gravity.CENTER);
        codeIn.setTextSize(18);
        sheet.addView(codeIn);
        final Runnable[] closer = new Runnable[1];
        TextView join = primaryBtn("进入群聊");
        LinearLayout.LayoutParams joinP = lp(-1, -2); joinP.setMargins(0, dp(14), 0, 0); join.setLayoutParams(joinP);
        join.setOnClickListener(v -> {
            String code = normalizeGroupCode(codeIn.getText().toString());
            if (!validGroupCode(code)) { toast("群代码要 4-20 位字母、数字、- 或 _"); return; }
            Group exist = db.groupByCode(code);
            if (exist == null) {
                // 第一个输入这个代码的人自动建群，后面输入相同代码的人进同一个群
                db.createGroup(code, "群聊 " + code, me());
                db.addMessage(me(), groupKey(code), me() + "创建了群聊，群代码 " + code, true, "system", "", 0);
                toast("已创建并进入群聊 " + code);
            } else if (!db.isGroupMember(code, me())) {
                db.addGroupMember(code, me());
                db.addMessage(me(), groupKey(code), me() + "加入了群聊", true, "system", "", 0);
                toast("已加入「" + exist.name + "」");
            } else {
                toast("你已经在这个群里了");
            }
            if (closer[0] != null) closer[0].run();
            new android.os.Handler().postDelayed(() -> openGroupChat(code), 260);
        });
        sheet.addView(join);
        TextView cancel = tv("取消", 15, SUB, false);
        cancel.setGravity(Gravity.CENTER); cancel.setPadding(0, dp(14), 0, dp(2));
        cancel.setOnClickListener(v -> { if (closer[0] != null) closer[0].run(); });
        sheet.addView(cancel);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
        codeIn.postDelayed(() -> { codeIn.requestFocus(); showKeyboard(codeIn); }, 320);
    }
    void showKeyboard(View v) {
        android.view.inputmethod.InputMethodManager imm =
            (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(v, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
    }
    void showGroupMentionPicker(String peer, EditText say) {
        java.util.List<String[]> members = db.groupMembers(groupCodeOf(peer));
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20)); sheet.setClipToOutline(true);
        sheet.setPadding(dp(16), dp(10), dp(16), dp(24));
        View grab = new View(this); grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(10));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        TextView title = tv("选择要提醒的人", 16, INK, true);
        title.setPadding(0, 0, 0, dp(8)); sheet.addView(title);
        final Runnable[] closer = new Runnable[1];
        LinearLayout list = col();
        // 微信式 @所有人 在最上面
        java.util.List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"所有人", ""});
        for (String[] m : members) if (!m[0].equals(me())) rows.add(m);
        for (String[] m : rows) {
            LinearLayout line = row(); line.setPadding(0, dp(9), 0, dp(9));
            if (m[0].equals("所有人")) {
                TextView at = tv("@", 20, GREEN, true); at.setGravity(Gravity.CENTER);
                at.setBackground(round(LIGHT, 20));
                at.setLayoutParams(lp(dp(40), dp(40))); line.addView(at);
            } else {
                line.addView(avatar(m[0], 40));
            }
            TextView nm = tv(m[0].equals("所有人") ? "所有人" : groupMemberDisplay(peer, m[0]), 15, INK, false);
            nm.setPadding(dp(12), 0, 0, 0); line.addView(nm);
            pressBg(line);
            final String pick = m[0].equals("所有人") ? "所有人" : groupMemberDisplay(peer, m[0]);
            line.setOnClickListener(v -> {
                insertAtCursor(say, pick + " ");
                if (closer[0] != null) closer[0].run();
                say.postDelayed(() -> { say.requestFocus(); showKeyboard(say); }, 280);
            });
            list.addView(line);
        }
        ScrollView sv = new ScrollView(this); sv.addView(list);
        sv.setVerticalScrollBarEnabled(false); sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.55f);
        sv.setLayoutParams(lp(-1, Math.min(rows.size() * dp(59), maxH)));
        sheet.addView(sv);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }
    void showGroupEditSheet(String title, String initial, String hint, boolean multi, StringCallback cb) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20)); sheet.setClipToOutline(true);
        sheet.setPadding(dp(18), dp(12), dp(18), dp(24));
        View grab = new View(this); grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(12));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        sheet.addView(tv(title, 17, INK, true));
        EditText in = input(hint, multi);
        in.setText(initial == null ? "" : initial);
        in.setSelection(in.getText().length());
        LinearLayout.LayoutParams inP = lp(-1, -2); inP.setMargins(0, dp(14), 0, 0); in.setLayoutParams(inP);
        sheet.addView(in);
        final Runnable[] closer = new Runnable[1];
        TextView save = primaryBtn("保存");
        LinearLayout.LayoutParams saveP = lp(-1, -2); saveP.setMargins(0, dp(14), 0, 0); save.setLayoutParams(saveP);
        save.setOnClickListener(v -> {
            String val = in.getText().toString().trim();
            if (closer[0] != null) closer[0].run();
            new android.os.Handler().postDelayed(() -> cb.onPick(val), 240);
        });
        sheet.addView(save);
        TextView cancel = tv("取消", 15, SUB, false);
        cancel.setGravity(Gravity.CENTER); cancel.setPadding(0, dp(14), 0, dp(2));
        cancel.setOnClickListener(v -> { if (closer[0] != null) closer[0].run(); });
        sheet.addView(cancel);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
        in.postDelayed(() -> { in.requestFocus(); showKeyboard(in); }, 320);
    }
    LinearLayout groupInfoRow(String label, String value, boolean red) {
        LinearLayout line = row();
        pressableInfoCard(line); line.setPadding(dp(16), dp(15), dp(16), dp(15));
        LinearLayout.LayoutParams p = lp(-1, -2); p.setMargins(0, dp(8), 0, 0); line.setLayoutParams(p);
        TextView lab = tv(label, 15, red ? RED : INK, false);
        LinearLayout.LayoutParams labP = lp(0, -2); labP.weight = 1; lab.setLayoutParams(labP);
        line.addView(lab);
        if (value != null && !value.isEmpty()) {
            TextView val = tv(value, 14, SUB, false);
            val.setSingleLine(true); val.setEllipsize(TextUtils.TruncateAt.END);
            val.setMaxWidth(dp(170)); val.setGravity(Gravity.END);
            line.addView(val);
        }
        TextView arrow = tv(" ›", 15, SUB, false); line.addView(arrow);
        return line;
    }
    void showAddGroupMemberSheet(String peer) {
        String code = groupCodeOf(peer);
        java.util.List<String[]> accounts = db.accounts();
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20)); sheet.setClipToOutline(true);
        sheet.setPadding(dp(16), dp(10), dp(16), dp(24));
        View grab = new View(this); grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(10));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        TextView title = tv("添加成员", 16, INK, true);
        title.setPadding(0, 0, 0, dp(4)); sheet.addView(title);
        TextView sub = tv("也可以把群代码 " + code + " 发给朋友，让他们输入代码进群", 13, SUB, false);
        sub.setPadding(0, 0, 0, dp(8)); sheet.addView(sub);
        final Runnable[] closer = new Runnable[1];
        LinearLayout list = col();
        int shown = 0;
        for (String[] acc : accounts) {
            if (db.isGroupMember(code, acc[0])) continue;
            shown++;
            LinearLayout line = row(); line.setPadding(0, dp(9), 0, dp(9));
            line.addView(avatar(acc[0], 40));
            TextView nm = tv(acc[0], 15, INK, false);
            nm.setPadding(dp(12), 0, 0, 0);
            LinearLayout.LayoutParams nmP = lp(0, -2); nmP.weight = 1; nm.setLayoutParams(nmP);
            line.addView(nm);
            TextView add = tv("添加", 13, GREEN, true);
            add.setBackground(round(LIGHT, 14)); add.setPadding(dp(12), dp(6), dp(12), dp(6));
            line.addView(add);
            pressBg(line);
            final String nick = acc[0];
            line.setOnClickListener(v -> {
                db.addGroupMember(code, nick);
                db.addMessage(me(), peer, me() + "邀请" + nick + "加入了群聊", true, "system", "", 0);
                toast("已添加 " + nick);
                if (closer[0] != null) closer[0].run();
                new android.os.Handler().postDelayed(() -> { popOverlay(); showGroupInfo(peer); }, 280);
            });
            list.addView(line);
        }
        if (shown == 0) {
            TextView e = tv("本机账号都已经在群里了", 14, SUB, false);
            e.setGravity(Gravity.CENTER); e.setPadding(0, dp(20), 0, dp(20)); list.addView(e);
        }
        sheet.addView(list);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }
    void showGroupInfo(String peer) {
        String code = groupCodeOf(peer);
        Group g = db.groupByCode(code);
        if (g == null) { toast("这个群聊不存在了"); return; }
        boolean owner = g.owner.equals(me());
        java.util.List<String[]> members = db.groupMembers(code);
        LinearLayout page = col(); page.setBackgroundColor(BG);
        page.addView(topBar("群聊信息(" + members.size() + ")", null));
        LinearLayout body = col(); body.setPadding(dp(14), dp(12), dp(14), dp(24));
        // 微信式成员宫格：头像+昵称，末尾 + 添加成员；群主长按成员可移出
        LinearLayout gridCard = col(); infoCard(gridCard);
        gridCard.setPadding(dp(10), dp(14), dp(10), dp(8));
        int cols = 5;
        int cells = members.size() + 1;
        for (int r = 0; r * cols < cells; r++) {
            LinearLayout gridRow = row(); gridRow.setGravity(Gravity.TOP);
            for (int cix = 0; cix < cols; cix++) {
                int idx = r * cols + cix;
                LinearLayout cell = col(); cell.setGravity(Gravity.CENTER_HORIZONTAL);
                LinearLayout.LayoutParams cellP = lp(0, -2); cellP.weight = 1;
                cellP.setMargins(0, 0, 0, dp(10)); cell.setLayoutParams(cellP);
                if (idx < members.size()) {
                    String nick = members.get(idx)[0];
                    cell.addView(avatar(nick, 48));
                    TextView nm = tv(groupMemberDisplay(peer, nick), 12, INK, false);
                    nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
                    nm.setGravity(Gravity.CENTER); nm.setMaxWidth(dp(62));
                    nm.setPadding(0, dp(5), 0, 0); cell.addView(nm);
                    if (nick.equals(g.owner)) {
                        TextView tag = tv("群主", 10, GREEN, true);
                        tag.setBackground(round(LIGHT, 7)); tag.setPadding(dp(5), dp(1), dp(5), dp(1));
                        LinearLayout.LayoutParams tagP = lp(-2, -2); tagP.setMargins(0, dp(3), 0, 0);
                        tag.setLayoutParams(tagP); cell.addView(tag);
                    }
                    cell.setOnClickListener(v -> showProfile(nick));
                    if (owner && !nick.equals(me())) {
                        cell.setOnLongClickListener(v -> {
                            vibrate();
                            showWeChatSheet(null, "将" + nick + "移出群聊？",
                                new String[]{"移出群聊"}, new boolean[]{true},
                                new Runnable[]{() -> {
                                    db.removeGroupMember(code, nick);
                                    db.addMessage(me(), peer, nick + "已被移出群聊", true, "system", "", 0);
                                    toast("已移出 " + nick);
                                    popOverlay(); showGroupInfo(peer);
                                }});
                            return true;
                        });
                    }
                } else if (idx == members.size()) {
                    TextView plus = tv("＋", 24, SUB, false);
                    plus.setGravity(Gravity.CENTER);
                    plus.setBackground(roundStroke(0xFFFFFFFF, 0xFFD5DFD5, 12));
                    plus.setLayoutParams(lp(dp(48), dp(48)));
                    cell.addView(plus);
                    TextView nm = tv("添加", 12, SUB, false);
                    nm.setGravity(Gravity.CENTER); nm.setPadding(0, dp(5), 0, 0); cell.addView(nm);
                    cell.setOnClickListener(v -> showAddGroupMemberSheet(peer));
                }
                gridRow.addView(cell);
            }
            gridCard.addView(gridRow);
        }
        body.addView(gridCard);
        // 群聊名称 / 群代码 / 群公告 / 我在群里的昵称
        LinearLayout nameRow = groupInfoRow("群聊名称", g.name, false);
        nameRow.setOnClickListener(v -> {
            if (!owner) { toast("只有群主能改群聊名称"); return; }
            showGroupEditSheet("群聊名称", g.name, "输入群聊名称", false, val -> {
                if (val.isEmpty()) { toast("群聊名称不能为空"); return; }
                if (val.length() > 20) { toast("群聊名称最多 20 个字"); return; }
                db.renameGroup(code, val);
                db.addMessage(me(), peer, me() + "修改群名为“" + val + "”", true, "system", "", 0);
                toast("群聊名称已修改");
                popOverlay(); showGroupInfo(peer);
            });
        });
        body.addView(nameRow);
        LinearLayout codeRow = groupInfoRow("群代码", code, false);
        codeRow.setOnClickListener(v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("群代码", code));
            toast("群代码已复制，发给朋友输入相同代码进群");
        });
        body.addView(codeRow);
        LinearLayout annRow = groupInfoRow("群公告", g.announcement.isEmpty() ? "未设置" : g.announcement, false);
        annRow.setOnClickListener(v -> {
            if (!owner) {
                showWeChatSheet("群公告", g.announcement.isEmpty() ? "暂无群公告" : g.announcement,
                    new String[]{"知道了"}, new boolean[]{false}, new Runnable[]{() -> {}});
                return;
            }
            showGroupEditSheet("群公告", g.announcement, "输入群公告", true, val -> {
                db.setGroupAnnouncement(code, val);
                if (!val.isEmpty()) db.addMessage(me(), peer, "群公告：" + val, true, "system", "", 0);
                toast(val.isEmpty() ? "群公告已清空" : "群公告已发布");
                popOverlay(); showGroupInfo(peer);
            });
        });
        body.addView(annRow);
        String myAlias = db.groupAlias(code, me());
        LinearLayout aliasRow = groupInfoRow("我在群里的昵称", myAlias.isEmpty() ? me() : myAlias, false);
        aliasRow.setOnClickListener(v -> showGroupEditSheet("我在群里的昵称", myAlias, "输入昵称，留空用原昵称", false, val -> {
            if (val.length() > 20) { toast("昵称最多 20 个字"); return; }
            db.setGroupAlias(code, me(), val);
            toast("群昵称已修改");
            popOverlay(); showGroupInfo(peer);
        }));
        body.addView(aliasRow);
        // 开关组：显示群成员昵称 / 消息免打扰 / 置顶聊天 / 提醒（+群主全员禁言）
        LinearLayout switchBox = col(); infoCard(switchBox);
        switchBox.setPadding(dp(16), dp(2), dp(16), dp(2));
        LinearLayout.LayoutParams sbP = lp(-1, -2); sbP.setMargins(0, dp(8), 0, 0); switchBox.setLayoutParams(sbP);
        java.util.List<String[]> switches = new ArrayList<>();
        switches.add(new String[]{"显示群成员昵称", "group_show_nick_"});
        switches.add(new String[]{"消息免打扰", "chat_mute_"});
        switches.add(new String[]{"置顶聊天", "chat_pin_"});
        switches.add(new String[]{"提醒", "chat_remind_"});
        for (int i = 0; i < switches.size(); i++) {
            LinearLayout line = row(); line.setPadding(0, dp(10), 0, dp(10));
            TextView lab = tv(switches.get(i)[0], 15, INK, false);
            LinearLayout.LayoutParams labP = lp(0, -2); labP.weight = 1; lab.setLayoutParams(labP);
            line.addView(lab);
            String key = acctKey(switches.get(i)[1], peer);
            boolean def = !switches.get(i)[1].equals("chat_mute_") && !switches.get(i)[1].equals("chat_pin_");
            line.addView(iosSwitch(prefs.getBoolean(key, def),
                checked -> { prefs.edit().putBoolean(key, checked).apply(); invalidateTabs(3); }));
            switchBox.addView(line);
            if (i < switches.size() - 1 || owner) {
                View div = new View(this); div.setBackgroundColor(0xFFEEF2EE);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(2), 0, dp(2), 0); div.setLayoutParams(divP);
                switchBox.addView(div);
            }
        }
        if (owner) {
            LinearLayout line = row(); line.setPadding(0, dp(10), 0, dp(10));
            TextView lab = tv("全员禁言", 15, INK, false);
            LinearLayout.LayoutParams labP = lp(0, -2); labP.weight = 1; lab.setLayoutParams(labP);
            line.addView(lab);
            line.addView(iosSwitch(g.muted, checked -> {
                db.setGroupMuted(code, checked);
                db.addMessage(me(), peer, checked ? "群主已开启全员禁言" : "群主已关闭全员禁言", true, "system", "", 0);
                toast(checked ? "已开启全员禁言" : "已关闭全员禁言");
            }));
            switchBox.addView(line);
        }
        body.addView(switchBox);
        LinearLayout searchRow = groupInfoRow("查找聊天记录", "", false);
        searchRow.setOnClickListener(v -> showChatSearch(peer));
        body.addView(searchRow);
        LinearLayout clearRow = groupInfoRow("清空聊天记录", "", false);
        clearRow.setOnClickListener(v -> showWeChatSheet(null, "和「" + g.name + "」的聊天记录会全部删掉（只删你看到的），删掉后不能恢复。",
            new String[]{"清空聊天记录"}, new boolean[]{true},
            new Runnable[]{() -> { db.clearMessages(me(), peer); toast("已清空"); popOverlay(); popOverlay(); showChat(peer); }}));
        body.addView(clearRow);
        TextView leave = tv(owner ? "解散群聊" : "删除并退出群聊", 16, 0xFFFA5151, false);
        leave.setGravity(Gravity.CENTER);
        pressableInfoCard(leave);
        leave.setPadding(dp(16), dp(15), dp(16), dp(15));
        LinearLayout.LayoutParams leaveP = lp(-1, -2); leaveP.setMargins(0, dp(8), 0, 0); leave.setLayoutParams(leaveP);
        leave.setOnClickListener(v -> showWeChatSheet(null,
            owner ? "解散后所有成员都不能再在这个群聊里发消息。" : "退出后将不再接收这个群聊的消息。",
            new String[]{owner ? "解散群聊" : "删除并退出"}, new boolean[]{true},
            new Runnable[]{() -> {
                if (owner) {
                    db.deleteGroup(code);
                    toast("群聊已解散");
                } else {
                    db.addMessage(me(), peer, me() + "退出了群聊", true, "system", "", 0);
                    db.removeGroupMember(code, me());
                    toast("已退出群聊");
                }
                prefs.edit().remove(acctKey("unread_chat_", peer)).remove(acctKey("unread_count_", peer)).apply();
                popOverlay(); popOverlay();
                invalidateTabs(3); tab = 3; showTab(3);
            }}));
        body.addView(leave);
        ScrollView sv = scroll(body);
        sv.setLayoutParams(lp(-1, 0)); ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        page.addView(sv);
        pushOverlay(page);
    }

    void showChatSearch(String peer) {
        LinearLayout page = col(); page.setBackgroundColor(BG);
        page.addView(topBar("查找聊天记录", null));
        LinearLayout body = col(); body.setPadding(dp(16), dp(12), dp(16), dp(24));
        EditText q = input("搜聊天内容", false);
        body.addView(q);
        LinearLayout results = col(); results.setPadding(0, dp(12), 0, 0);
        body.addView(results);
        Runnable render = () -> {
            results.removeAllViews();
            String key = q.getText().toString().trim();
            int n = 0;
            for (Msg m : db.messages(me(), peer)) {
                String text = "voice".equals(m.kind) ? "[语音]" : "image".equals(m.kind) ? "[照片]" : "video".equals(m.kind) ? "[视频]"
                    : "recall".equals(m.kind) ? "撤回了一条消息" : stripQuoteBody(m.body);
                if (!key.isEmpty() && !text.contains(key)) continue;
                String who = m.mine ? "我" : isGroupPeer(peer) ? groupMemberDisplay(peer, m.sender) : peer;
                TextView line = tv(who + "：" + text, 15, INK, false);
                line.setBackground(softCard(12)); line.setPadding(dp(14), dp(11), dp(14), dp(11));
                LinearLayout.LayoutParams lpL = lp(-1, -2); lpL.setMargins(0, 0, 0, dp(8)); line.setLayoutParams(lpL);
                results.addView(line); n++;
            }
            if (n == 0) results.addView(tv("没有找到", 15, SUB, false));
        };
        render.run();
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { render.run(); }
            public void afterTextChanged(Editable s) {}
        });
        ScrollView sv = scroll(body);
        sv.setLayoutParams(lp(-1, 0)); ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        page.addView(sv);
        pushOverlay(page);
    }

    // ================= v114 开发者模式 =================
    // 我的页「开发者模式」输特定代码进入；可任意改任意帖子的点赞/收藏/评论数。
    // 评论数增加时本地生成模拟评论（网名+头像+紧扣帖子标题/正文/标签的评论，
    // 含楼中回复）；减少时优先删机器人评论，不够再删最新评论，应用后三数与设置一致。
    static final String DEV_CODE = "LOCAL-DEMO";
    // v116 网名池：微信/抖音式自然网名混排，不用真实姓名式批量名
    static final String[] DEV_NET_NAMES = {
            "三分糖去冰", "早八困成狗", "食堂干饭侠", "momo", "小熊软糖", "晚风吹过操场", "一颗青柠", "干饭第一名",
            "今天也要开心鸭", "雾里看花", "芝士就是力量", "熬夜冠军", "图书馆钉子户", "操场夜跑者", "奶茶续命中",
            "橘子海", "星星收藏家", "云朵制造机", "快乐源泉", "咸鱼翻身中", "努力搬砖中", "佛系青年", "追风少年",
            "夜猫子本猫", "早起失败者", "期末冲刺人", "宿舍夜话会", "江边吹晚风", "江边看晚霞", "江边小浪花",
            "食堂汤真香", "糯米糕本糕", "小吃加辣王", "热干面加蛋", "冰美式续命", "草莓奶盖", "抹茶星冰乐",
            "青柠气泡水", "橘子汽水", "桃子乌龙茶", "葡萄冰萃", "西瓜中间那口", "芒果糯米饭", "芋泥波波",
            "小鱼干", "猫猫祟祟", "狗头保命", "熊猫眼本眼", "兔子警官", "狐狸尾巴", "小鹿乱撞", "鲸鱼与海",
            "Lucky小鱼", "Mia米娅", "Leo小狮子", "Luna露娜", "Ryan瑞恩", "Emma艾玛", "Kevin凯文", "Ava艾娃",
            "Lucas卢卡", "Sophia苏菲", "Jack杰克", "Olivia奥莉", "Noah诺亚", "Ella艾拉", "Owen欧文", "Ruby露比",
            "阿哲不熬夜", "小满胜万全", "林间小鹿", "周周复周周", "吴所谓", "郑好遇见你", "何必当初", "谢天谢地",
            "xiao_yu_666", "sunny_day", "moonlight", "starry_night", "happy_cat", "cool_boy99", "sweet_girl",
            "dreamer", "wanderer", "night_owl", "early_bird", "book_worm", "foodie", "traveler", "music_lover",
            "一二三四五", "六六六", "八八八", "九九九", "零零后", "九五后", "零五后", "一零后",
            "校园小雨", "江边小哥", "邻市小妹", "老乡同学", "山里小伙", "温泉姑娘", "手工瓷器", "山间云雾",
            "不吃香菜", "多放辣谢谢", "去冰少糖", "珍珠加倍", "椰果不要", "芋圆啵啵", "布丁奶茶", "柠檬水本水",
            "下雨天睡觉", "晴天去江边", "阴天也快乐", "多云转晴", "晚霞收藏家", "日落贩卖机", "月亮邮递员", "星星不打烊",
            "课间十分钟", "下课铃响了", "食堂排队王", "宿舍楼下见", "图书馆常客", "自习室钉子户", "操场散步中", "江边骑行侠",
            "打球不打架", "上分靠队友", "游戏狙击手", "开黑缺一人", "听脚步选手", "残局大师", "奶妈本妈", "坦克在前面",
            "momo酱", "MoMo", "momo呀", "是momo啊", "momo不熬夜", "小momo", "MOMO子", "momo的日常",
            "zhangsan_01", "lisi_666", "wangwu88", "xiaoming_9", "xiaohong_7", "daming2024", "ahqiang_3", "meimei_520",
            "Aria阿丽亚", "Ben本本", "Coco可可", "Daisy雏菊", "Ethan伊森", "Fiona菲奥娜", "Grace格蕾丝", "Henry亨利",
            "Ivy常春藤", "Jason杰森", "Kiki琪琪", "Lily莉莉", "Max麦克斯", "Nina妮娜", "Oscar奥斯卡", "Paul保罗",
            "睡不醒的猫", "起不来的我", "干饭不积极", "减肥明天开始", "奶茶戒不掉", "熬夜秃头中", "早八毁灭者", "周末补觉王",
            "。", "…", "无名氏", "路人甲", "吃瓜群众", "围观群众", "潜水员", "冒泡了",
            "校园散步中", "湖边看晚霞", "操场吹晚风", "图书馆见", "食堂二楼见", "宿舍楼下见", "校门口集合", "湖边散步"
    };

    boolean devMode() { return prefs != null && prefs.getBoolean("dev_mode", false); }
    static String fmtCount(int n) {
        if (n < 10000) return "" + n;
        if (n < 100000000) {
            String s = String.format(java.util.Locale.CHINA, "%.1f", n / 10000.0);
            return (s.endsWith(".0") ? s.substring(0, s.length() - 2) : s) + "万";
        }
        String s = String.format(java.util.Locale.CHINA, "%.1f", n / 100000000.0);
        return (s.endsWith(".0") ? s.substring(0, s.length() - 2) : s) + "亿";
    }

    void showDevCodeSheet() {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20));
        sheet.setClipToOutline(true);
        sheet.setPadding(dp(18), dp(12), dp(18), dp(26));
        View grab = new View(this);
        grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(12));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        sheet.addView(tv("开发者模式", 18, INK, true));
        TextView sub = tv("输入开发者代码进入", 13, SUB, false);
        sub.setPadding(0, dp(6), 0, dp(14)); sheet.addView(sub);
        EditText code = input("输入开发者代码", false);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        sheet.addView(code);
        TextView go = primaryBtn("进入开发者模式");
        LinearLayout.LayoutParams goP = lp(-1, -2); goP.setMargins(0, dp(16), 0, 0); go.setLayoutParams(goP);
        sheet.addView(go);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        final Runnable[] closer = {sheetCloser(dim, sheet)};
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        go.setOnClickListener(v -> {
            String s = code.getText().toString().trim();
            if (!DEV_CODE.equalsIgnoreCase(s)) {
                toast("代码不对");
                code.animate().translationX(dp(6)).setDuration(45)
                    .withEndAction(() -> code.animate().translationX(-dp(6)).setDuration(45)
                    .withEndAction(() -> code.animate().translationX(0).setDuration(45).start()).start()).start();
                return;
            }
            prefs.edit().putBoolean("dev_mode", true).apply();
            hideKeyboard(code);
            closer[0].run();
            toast("已进入开发者模式");
            invalidateTabs(4);
            showDevPage();
        });
        pushOverlay(dim);
        sheetIn(dim, sheet);
        code.postDelayed(() -> focusSay(code), 260);
    }

    void showDevPage() {
        if (!devMode()) { showDevCodeSheet(); return; }
        LinearLayout page = col(); page.setBackgroundColor(BG);
        page.addView(topBar("开发者模式", null));
        LinearLayout body = col(); body.setPadding(dp(16), dp(10), dp(16), dp(28));

        // 顶部状态卡：一眼看清已开启 + 全站数据概况，不再是一段灰字说明
        LinearLayout head = col();
        head.setBackground(grad(0xFF1F7A4D, 0xFF2E9E6B, 18));
        head.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout headTop = row();
        TextView headTitle = tv("开发者模式已开启", 16, 0xFFFFFFFF, true);
        LinearLayout.LayoutParams htP = lp(0, -2); htP.weight = 1; headTitle.setLayoutParams(htP);
        headTop.addView(headTitle);
        TextView badge = tv("DEV", 11, 0xFF1F7A4D, true);
        badge.setGravity(Gravity.CENTER); badge.setBackground(round(0xFFFFFFFF, 10));
        badge.setPadding(dp(8), dp(3), dp(8), dp(3)); headTop.addView(badge);
        head.addView(headTop);
        TextView headSub = tv("点任意帖子改点赞 / 收藏 / 评论数，评论变多会紧扣帖子标题和内容生成模拟评论，同一帖子内严格去重", 12, 0xFFE3F2E8, false);
        headSub.setLineSpacing(dp(3), 1f); headSub.setPadding(0, dp(6), 0, 0); head.addView(headSub);
        TextView headStats = tv("", 12, 0xFFFFFFFF, true);
        headStats.setPadding(0, dp(10), 0, 0); head.addView(headStats);
        body.addView(head);

        EditText search = input("搜标题、正文、作者、标签或板块", false);
        LinearLayout.LayoutParams searchP = lp(-1, -2); searchP.setMargins(0, dp(14), 0, dp(10)); search.setLayoutParams(searchP);
        body.addView(search);

        // 板块筛选胶囊（横滑）
        String[] filters = {"全部", "帖子", "二手交易", "寻物启事", "失物招领", "互助求助"};
        String[] filterLabels = {"全部", "帖子", "二手", "寻物", "失物", "互助"};
        final String[] curFilter = {"全部"};
        LinearLayout chipRow = row();
        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.addView(chipRow);
        LinearLayout.LayoutParams chipScrollP = lp(-1, -2); chipScrollP.setMargins(0, 0, 0, dp(4));
        chipScroll.setLayoutParams(chipScrollP);
        body.addView(chipScroll);
        TextView countLine = tv("", 12, SUB, false);
        countLine.setPadding(dp(2), dp(6), 0, dp(8)); body.addView(countLine);

        LinearLayout list = col(); body.addView(list);
        final Runnable[] render = new Runnable[1];
        final TextView[] chipViews = new TextView[filters.length];
        for (int i = 0; i < filters.length; i++) {
            final String f = filters[i];
            TextView c = chip(filterLabels[i], i == 0);
            c.setTextSize(13); c.setPadding(dp(14), dp(6), dp(14), dp(6));
            LinearLayout.LayoutParams cP = lp(-2, -2); cP.setMargins(0, 0, dp(8), 0); c.setLayoutParams(cP);
            chipViews[i] = c;
            c.setOnClickListener(v -> {
                curFilter[0] = f;
                for (int k = 0; k < filters.length; k++) {
                    boolean sel = filters[k].equals(f);
                    chipViews[k].setTextColor(sel ? 0xFFFFFFFF : INK);
                    chipViews[k].setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                    chipViews[k].setBackground(round(sel ? GREEN : LIGHT, 20));
                }
                render[0].run();
            });
            chipRow.addView(c);
        }
        render[0] = () -> {
            list.removeAllViews();
            String q = search.getText().toString().trim().toLowerCase(java.util.Locale.CHINA);
            List<Post> posts = db.allPostsForDev();
            long totalLikes = 0, totalFavs = 0;
            for (Post p : posts) { totalLikes += p.likes; totalFavs += p.favs; }
            headStats.setText(posts.size() + " 篇帖子 · ❤ " + fmtCount((int) Math.min(Integer.MAX_VALUE, totalLikes))
                + " · ☆ " + fmtCount((int) Math.min(Integer.MAX_VALUE, totalFavs))
                + " · 机器人评论 " + db.devBotCommentCount() + " 条");
            int shown = 0;
            for (Post p : posts) {
                if (!"全部".equals(curFilter[0]) && !curFilter[0].equals(p.kind == null ? "" : p.kind)) continue;
                String hay = ((p.title == null ? "" : p.title) + " " + (p.body == null ? "" : p.body)
                    + " " + (p.author == null ? "" : p.author) + " " + (p.tags == null ? "" : p.tags)
                    + " " + (p.kind == null ? "" : p.kind)).toLowerCase(java.util.Locale.CHINA);
                if (!q.isEmpty() && !hay.contains(q)) continue;
                shown++;
                LinearLayout card = col();
                card.setBackground(roundStroke(CARD, 0xFFE1E8E1, 16));
                card.setClipToOutline(true);
                card.setPadding(dp(14), dp(12), dp(14), dp(12));
                LinearLayout.LayoutParams cardP = lp(-1, -2); cardP.setMargins(0, 0, 0, dp(10)); card.setLayoutParams(cardP);
                // 第一行：头像 + 作者/板块 + 右边箭头
                LinearLayout top = row();
                top.addView(avatar(p.author == null ? "" : p.author, 30));
                LinearLayout who = col();
                LinearLayout.LayoutParams whoP = lp(0, -2); whoP.weight = 1; whoP.setMargins(dp(9), 0, dp(8), 0);
                who.setLayoutParams(whoP);
                TextView authorTv = tv(displayName(p.author == null ? "" : p.author), 13, INK, true);
                authorTv.setSingleLine(true); authorTv.setEllipsize(TextUtils.TruncateAt.END); who.addView(authorTv);
                who.addView(tv((p.kind == null || p.kind.isEmpty() ? "帖子" : p.kind)
                    + (p.location == null || p.location.isEmpty() ? "" : " · " + p.location), 11, SUB, false));
                top.addView(who);
                TextView arrow = tv("›", 20, SUB, false); top.addView(arrow);
                card.addView(top);
                TextView t = tv(p.title == null || p.title.isEmpty() ? "（无标题）" : p.title, 15, INK, true);
                t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END);
                t.setLineSpacing(dp(2), 1f); t.setPadding(0, dp(9), 0, 0); card.addView(t);
                String preview = devCleanText(p.body == null ? "" : p.body);
                if (!preview.isEmpty() && !preview.equals(devCleanText(p.title == null ? "" : p.title))) {
                    TextView pv = tv(preview, 13, SUB, false);
                    pv.setMaxLines(2); pv.setEllipsize(TextUtils.TruncateAt.END);
                    pv.setLineSpacing(dp(3), 1f); pv.setPadding(0, dp(4), 0, 0); card.addView(pv);
                }
                // 数据行：三格等宽小胶囊，一眼看清当前三数
                LinearLayout stats = row(); stats.setPadding(0, dp(11), 0, 0);
                String[][] cells = {{"❤ 点赞", fmtCount(p.likes)}, {"☆ 收藏", fmtCount(p.favs)},
                    {"💬 评论", fmtCount(db.commentCount(p.id))}};
                for (int ci = 0; ci < cells.length; ci++) {
                    LinearLayout cell = col(); cell.setGravity(Gravity.CENTER);
                    cell.setBackground(round(0xFFF4F8F4, 12));
                    cell.setPadding(dp(4), dp(7), dp(4), dp(7));
                    LinearLayout.LayoutParams cellP = lp(0, -2); cellP.weight = 1;
                    if (ci > 0) cellP.setMargins(dp(8), 0, 0, 0);
                    cell.setLayoutParams(cellP);
                    TextView num = tv(cells[ci][1], 15, INK, true); num.setGravity(Gravity.CENTER);
                    TextView lab = tv(cells[ci][0], 11, SUB, false); lab.setGravity(Gravity.CENTER);
                    cell.addView(num); cell.addView(lab);
                    stats.addView(cell);
                }
                card.addView(stats);
                // 按压反馈：恢复时还原白卡描边（旧版 pressBg 把背景清成透明，卡片白底会消失）
                card.setOnTouchListener((x, e) -> {
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN)
                        x.setBackground(roundStroke(0xFFF4F8F4, 0xFFCFE4D6, 16));
                    else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL)
                        x.setBackground(roundStroke(CARD, 0xFFE1E8E1, 16));
                    return false;
                });
                final long pid = p.id;
                card.setOnClickListener(v -> showDevEditSheet(pid, render[0]));
                list.addView(card);
            }
            countLine.setText(shown == 0 ? "" : "共 " + shown + " 篇 · 点卡片改数");
            if (shown == 0) {
                TextView e = tv("没有找到帖子，换个关键词试试", 14, SUB, false);
                e.setGravity(Gravity.CENTER); e.setPadding(0, dp(30), 0, dp(30)); list.addView(e);
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { render[0].run(); }
            public void afterTextChanged(Editable s) {}
        });
        render[0].run();
        TextView exit = tv("退出开发者模式", 15, RED, true);
        exit.setGravity(Gravity.CENTER);
        exit.setBackground(roundStroke(CARD, 0xFFF3C6C8, 24)); exit.setPadding(0, dp(13), 0, dp(13));
        LinearLayout.LayoutParams exitP = lp(-1, -2); exitP.setMargins(0, dp(8), 0, 0); exit.setLayoutParams(exitP);
        exit.setOnClickListener(v -> {
            prefs.edit().putBoolean("dev_mode", false).apply();
            toast("已退出开发者模式");
            invalidateTabs(4);
            popOverlay();
        });
        body.addView(exit);
        ScrollView sv = scroll(body);
        sv.setLayoutParams(lp(-1, 0)); ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        page.addView(sv);
        pushOverlay(page);
        // v116：把旧版模拟评论在后台重写为紧扣帖子、帖内严格去重
        new Thread(() -> {
            boolean changed = false;
            try { changed = devRepairBots(); } catch (Exception ignored) {}
            if (changed) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                avatarPathCache.clear(); bitmapCache.clear();
                render[0].run();
            });
        }).start();
    }

    void showDevEditSheet(long postId, Runnable after) {
        Post p = db.post(postId);
        if (p == null) { toast("帖子不存在"); return; }
        int curComments = db.commentCount(postId);
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col(); sheet.setBackground(sheetBg(CARD, 20));
        sheet.setClipToOutline(true);
        sheet.setPadding(dp(18), dp(12), dp(18), dp(26));
        View grab = new View(this);
        grab.setBackground(round(0xFFD8DEDA, 3));
        LinearLayout.LayoutParams grabP = lp(dp(40), dp(4));
        grabP.gravity = Gravity.CENTER_HORIZONTAL; grabP.setMargins(0, 0, 0, dp(12));
        grab.setLayoutParams(grabP); sheet.addView(grab);
        sheet.addView(tv("开发者改数", 18, INK, true));
        TextView sub = tv(p.title == null ? "" : p.title, 13, SUB, false);
        sub.setSingleLine(true); sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, dp(6), 0, dp(6)); sheet.addView(sub);
        final EditText[] inputs = new EditText[3];
        String[] labels = {"点赞数", "收藏数", "评论条数"};
        int[] cur = {p.likes, p.favs, curComments};
        for (int i = 0; i < 3; i++) {
            LinearLayout line = row(); line.setPadding(0, dp(8), 0, dp(2));
            TextView lab = tv(labels[i], 15, INK, true);
            LinearLayout.LayoutParams labP = lp(dp(76), -2); lab.setLayoutParams(labP); line.addView(lab);
            final EditText in = input("0", false);
            in.setInputType(InputType.TYPE_CLASS_NUMBER);
            in.setText("" + cur[i]); in.setSelection(in.getText().length());
            in.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams inP = lp(0, -2); inP.weight = 1; in.setLayoutParams(inP);
            inputs[i] = in;
            TextView minus = devStepBtn("−", in, -1);
            TextView plus = devStepBtn("＋", in, 1);
            line.addView(minus); line.addView(in); line.addView(plus);
            sheet.addView(line);
            LinearLayout quick = row(); quick.setPadding(dp(76), dp(4), 0, dp(2));
            for (int step : new int[]{10, 100, 1000}) {
                TextView q = chip("+" + step, false);
                q.setTextSize(12); q.setPadding(dp(10), dp(4), dp(10), dp(4));
                LinearLayout.LayoutParams qP = lp(-2, -2); qP.setMargins(0, 0, dp(6), 0); q.setLayoutParams(qP);
                q.setOnClickListener(v -> devBump(in, step));
                quick.addView(q);
            }
            sheet.addView(quick);
        }
        TextView hint = tv("评论条数最多 1000。变多会紧扣这篇帖子的标题、正文和标签生成模拟评论，同一帖子内不重复，变少优先删机器人评论、不够删最新评论。", 12, SUB, false);
        hint.setLineSpacing(dp(3), 1f); hint.setPadding(0, dp(10), 0, 0); sheet.addView(hint);
        TextView apply = primaryBtn("应用");
        LinearLayout.LayoutParams applyP = lp(-1, -2); applyP.setMargins(0, dp(16), 0, 0); apply.setLayoutParams(applyP);
        sheet.addView(apply);
        dim.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        final Runnable[] closer = {sheetCloser(dim, sheet)};
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        final boolean[] busy = {false};
        Runnable doApply = () -> {
            if (busy[0]) return;
            int likes, favs, comments;
            try {
                likes = devParseCount(inputs[0]); favs = devParseCount(inputs[1]); comments = devParseCount(inputs[2]);
            } catch (Exception e) { toast("填数字，0 或正整数"); return; }
            if (likes > 99999999 || favs > 99999999) { toast("点赞/收藏最多 99999999"); return; }
            if (comments > 1000) { toast("评论条数最多 1000"); return; }
            busy[0] = true; apply.setText("应用中…"); apply.setAlpha(0.7f);
            hideKeyboard(inputs[0]);
            final int fLikes = likes, fFavs = favs, fComments = comments;
            new Thread(() -> {
                String err = null;
                try { devApplyCounts(postId, fLikes, fFavs, fComments); }
                catch (Exception e) { err = e.getMessage(); }
                final String fErr = err;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    if (fErr != null) {
                        busy[0] = false; apply.setText("应用"); apply.setAlpha(1f);
                        toast("应用失败：" + fErr);
                        return;
                    }
                    invalidateTabs(0, 1, 4);
                    closer[0].run();
                    toast("已应用：点赞 " + fmtCount(fLikes) + " · 收藏 " + fmtCount(fFavs) + " · 评论 " + fComments);
                    if (after != null) after.run();
                });
            }).start();
        };
        apply.setOnClickListener(v -> {
            int comments;
            try { comments = devParseCount(inputs[2]); }
            catch (Exception e) { toast("填数字，0 或正整数"); return; }
            if (comments < curComments) {
                showWeChatSheet(null, "评论从 " + curComments + " 条减到 " + comments + " 条，会删掉多出来的评论（优先删机器人评论），删掉不能恢复。",
                    new String[]{"确认应用"}, new boolean[]{true},
                    new Runnable[]{doApply});
            } else doApply.run();
        });
        pushOverlay(dim);
        sheetIn(dim, sheet);
    }
    TextView devStepBtn(String s, EditText in, int delta) {
        TextView b = tv(s, 18, 0xFF1F7A4D, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(LIGHT, 16));
        LinearLayout.LayoutParams p = lp(dp(40), dp(40));
        p.setMargins(delta < 0 ? 0 : dp(8), 0, delta < 0 ? dp(8) : 0, 0);
        b.setLayoutParams(p);
        b.setOnClickListener(v -> devBump(in, delta));
        return b;
    }
    void devBump(EditText in, int delta) {
        long n = 0;
        try { n = Long.parseLong(in.getText().toString().trim()); } catch (Exception ignored) {}
        n = Math.max(0, Math.min(99999999L, n + delta));
        in.setText("" + n); in.setSelection(in.getText().length());
    }
    int devParseCount(EditText in) {
        String s = in.getText().toString().trim();
        if (s.isEmpty()) throw new NumberFormatException("empty");
        long n = Long.parseLong(s);
        if (n < 0 || n > Integer.MAX_VALUE) throw new NumberFormatException("range");
        return (int) n;
    }

    static class DevCommentPlan {
        String nick, body, replyTo = "", location = "";
        int parentIndex = -1, likes = 0;
        long ts = 0;
    }
    void devApplyCounts(long postId, int likes, int favs, int comments) {
        Post p = db.post(postId);
        if (p == null) throw new IllegalStateException("帖子不存在");
        int cur = db.commentCount(postId);
        List<DevCommentPlan> plans = new ArrayList<>();
        if (comments > cur) plans = devMakeBotComments(p, comments - cur);
        db.devBegin();
        try {
            db.devSetCounts(postId, likes, favs);
            if (comments < cur) db.devDeleteExcessComments(postId, comments);
            else if (!plans.isEmpty()) {
                Map<Integer, Long> idByIndex = new HashMap<>();
                for (int i = 0; i < plans.size(); i++) {
                    DevCommentPlan plan = plans.get(i);
                    long parent = plan.parentIndex >= 0 && idByIndex.containsKey(plan.parentIndex)
                        ? idByIndex.get(plan.parentIndex) : 0;
                    long cid = db.devInsertBotComment(postId, plan.nick, plan.body, parent,
                        parent > 0 ? plan.replyTo : "", plan.location, plan.likes, plan.ts);
                    idByIndex.put(i, cid);
                }
            }
            db.devCommit();
        } finally { db.devEnd(); }
    }

    List<DevCommentPlan> devMakeBotComments(Post p, int add) {
        java.util.Random rnd = new java.util.Random(System.nanoTime() ^ (p.id * 2654435761L));
        int botNeed = Math.max(1, Math.min(add, 240)); // v116 同一帖子内尽量不重名
        List<String> bots = devEnsureBots(botNeed, rnd);
        List<DevCommentPlan> plans = new ArrayList<>();
        // v116 帖内去重：已有评论（真人+旧机器人）全部进归一化集合，新生成不与任何一条重复/近重复
        java.util.Set<String> usedNorm = new java.util.HashSet<>();
        java.util.Set<String> usedPrefix = new java.util.HashSet<>();
        for (Comment old : db.devAllComments(p.id)) {
            usedNorm.add(devNormText(old.body));
            usedPrefix.add(devPrefixKey(old.body));
        }
        long now = System.currentTimeMillis();
        long window = Math.max(3600000L, Math.min(21L * 86400000L, now - Math.max(0, p.ts)));
        List<Integer> topIndexes = new ArrayList<>();
        int botCursor = rnd.nextInt(bots.size());
        String prevNick = "";
        for (int i = 0; i < add; i++) {
            DevCommentPlan plan = new DevCommentPlan();
            // 作者轮换而非随机抽：同一机器人不连着出现、也不回自己的楼
            plan.nick = bots.get(botCursor % bots.size()); botCursor++;
            if (plan.nick.equals(prevNick) && bots.size() > 1) { plan.nick = bots.get(botCursor % bots.size()); botCursor++; }
            boolean reply = topIndexes.size() >= 2 && rnd.nextInt(100) < 22;
            if (reply) {
                int parentIndex = topIndexes.get(rnd.nextInt(topIndexes.size()));
                plan.parentIndex = parentIndex;
                plan.replyTo = plans.get(parentIndex).nick;
                if (plan.replyTo.equals(plan.nick) && bots.size() > 1) {
                    plan.nick = bots.get(botCursor % bots.size()); botCursor++;
                }
                plan.body = devReplyText(p, plans.get(parentIndex).body, rnd, usedNorm, usedPrefix);
            } else {
                plan.body = devCommentText(p, rnd, usedNorm, usedPrefix);
                topIndexes.add(i);
            }
            usedNorm.add(devNormText(plan.body));
            usedPrefix.add(devPrefixKey(plan.body));
            prevNick = plan.nick;
            double frac = (i + 0.15 + rnd.nextDouble() * 0.7) / Math.max(1, add);
            plan.ts = now - window + (long) (window * Math.min(1.0, frac));
            if (plan.parentIndex >= 0) plan.ts = Math.min(now - 1000, Math.max(plan.ts, plans.get(plan.parentIndex).ts + 60000 + rnd.nextInt(3600000)));
            int roll = rnd.nextInt(100);
            plan.likes = roll < 55 ? rnd.nextInt(4) : roll < 85 ? 4 + rnd.nextInt(15) : roll < 97 ? 19 + rnd.nextInt(42) : 61 + rnd.nextInt(120);
            plan.location = rnd.nextInt(100) < 55 ? "示例城市"
                : devPick(rnd, new String[]{"示例大学", "邻近城市", "校园", "", "", "", ""});
            plans.add(plan);
        }
        return plans;
    }

    String devFreshBotNick(java.util.Random rnd, List<String> exclude) {
        java.util.List<String> pool = new ArrayList<>(java.util.Arrays.asList(DEV_NET_NAMES));
        java.util.Collections.shuffle(pool, rnd);
        for (String n : pool) if (!exclude.contains(n) && !db.devNickTaken(n)) return n;
        // 池子用完后组合网名：日常词×后缀 / 英文×中文 / 拼音缩写×数字，仍是网名不是真实姓名
        String[] cores = {"青柠", "晚风", "橘子", "奶茶", "云朵", "星星", "月亮", "江边", "操场", "食堂",
            "图书馆", "宿舍", "早八", "夜跑", "小吃", "热汤", "西瓜", "草莓", "抹茶", "气泡水",
            "小猫", "小狗", "熊猫", "兔子", "小鹿", "鲸鱼", "海岛", "晚霞", "日落", "下雨天"};
        String[] tails = {"侠", "本侠", "收藏家", "制造机", "续命中", "不熬夜", "困成狗", "真香", "本糕", "加辣王",
            "去冰", "少糖", "加倍", "本水", "邮递员", "贩卖机", "钉子户", "夜话会", "散步中", "见"};
        String[] en = {"lucky", "sunny", "moon", "star", "happy", "cool", "sweet", "dream", "night", "early",
            "momo", "coco", "kiki", "lily", "nina", "max", "leo", "ava", "mia", "ruby"};
        for (int i = 0; i < 300; i++) {
            String cand;
            int style = rnd.nextInt(4);
            if (style == 0) cand = cores[rnd.nextInt(cores.length)] + tails[rnd.nextInt(tails.length)];
            else if (style == 1) cand = en[rnd.nextInt(en.length)] + cores[rnd.nextInt(cores.length)];
            else if (style == 2) cand = en[rnd.nextInt(en.length)] + "_" + (10 + rnd.nextInt(990));
            else cand = cores[rnd.nextInt(cores.length)] + (10 + rnd.nextInt(90));
            if (!exclude.contains(cand) && !db.devNickTaken(cand)) return cand;
        }
        return null;
    }
    boolean devLooksLikeRealName(String nick) {
        if (nick == null) return false;
        java.util.Set<String> pool = new java.util.HashSet<>(java.util.Arrays.asList(DEV_NET_NAMES));
        if (pool.contains(nick)) return false;
        if (nick.length() < 2 || nick.length() > 4) return false;
        for (int i = 0; i < nick.length(); i++) {
            char c = nick.charAt(i);
            if (c < 0x4E00 || c > 0x9FFF) return false;
        }
        String surnames = "赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨朱秦尤许何吕施张孔曹严华金魏陶姜戚谢邹喻柏水窦章云苏潘葛奚范彭郎鲁韦昌马苗凤花方俞任袁柳酆鲍史唐费廉岑薛雷贺倪汤滕殷罗毕郝邬安常乐于时傅皮卞齐康伍余元卜顾孟平黄和穆萧尹姚邵湛汪祁毛禹狄米贝明臧计伏成戴谈宋茅庞熊纪舒屈项祝董梁杜阮蓝闵席季麻强贾路娄危江童颜郭梅盛林刁钟徐邱骆高夏蔡田樊胡凌霍虞万支柯昝管卢莫经房裘缪干解应宗丁宣贲邓郁单杭洪包诸左石崔吉钮龚程嵇邢滑裴陆荣翁荀羊於惠甄曲家封芮羿储靳汲邴糜松井段富巫乌焦巴弓牧隗山谷车侯宓蓬全郗班仰秋仲伊宫宁仇栾暴甘钭厉戎祖武符刘景詹束龙叶幸司韶郜黎蓟薄印宿白怀蒲邰从鄂索咸籍赖卓蔺屠蒙池乔阴胥能苍双闻莘党翟谭贡劳逄姬申扶堵冉宰郦雍郤璩桑桂濮牛寿通边扈燕冀郏浦尚农温别庄晏柴瞿阎充慕连茹习宦艾鱼容向古易慎戈廖庾终暨居衡步都耿满弘匡国文寇广禄阙东欧殳沃利蔚越夔隆师巩厍聂晁勾敖融冷訾辛阚那简饶空曾毋沙乜养鞠须丰巢关蒯相查后荆红游竺权逯盖益桓公";
        return surnames.indexOf(nick.charAt(0)) >= 0;
    }
    List<String> devEnsureBots(int need, java.util.Random rnd) {
        devRenameBotsToNetNames(rnd);
        List<String> bots = new ArrayList<>(db.devBotNicks());
        java.util.Collections.shuffle(bots, rnd);
        String[] nickPool = DEV_NET_NAMES;
        String[] bios = {
            "示例大学在读，日常摸鱼", "喜欢拍照和干饭", "早八人，早八魂", "图书馆和操场两点一线",
            "爱打球，也爱熬夜", "示例城市本地人，欢迎来玩", "正在努力不挂科", "奶茶三分糖去冰",
            "喜欢听歌和夜跑", "宿舍四人组编外成员", "记录校园日常", "佛系青年，快乐第一",
            "游戏萌新，求带", "干饭不积极，思想有问题", "期末周限定努力", "热爱生活，慢慢来"
        };
        int guard = 0;
        while (bots.size() < need && guard++ < need * 4 + 200) {
            String nick = devFreshBotNick(rnd, bots);
            if (nick == null) break;
            String gender = rnd.nextBoolean() ? "男" : "女";
            String age = "" + (18 + rnd.nextInt(6));
            String uid;
            do { uid = "" + (100000 + rnd.nextInt(900000)); } while (db.devUidTaken(uid));
            String avatar = devAvatarFile(nick, rnd.nextInt());
            db.devEnsureBotProfile(nick, gender, age, uid, bios[rnd.nextInt(bios.length)], avatar);
            if (!avatar.isEmpty()) avatarPathCache.put(nick, avatar);
            bots.add(nick);
        }
        // v116 旧头像自动换网上真实照片感头像（并行抓）；没网抓不到保留旧头像，下次再换，不回退绘制图标
        java.util.List<String> needAvatar = new ArrayList<>();
        for (String nick : bots) {
            String path = db.profile(nick)[5];
            if (path.isEmpty() || !new java.io.File(path).exists() || !path.contains("_v116")) needAvatar.add(nick);
        }
        if (!needAvatar.isEmpty()) {
            java.util.concurrent.ExecutorService poolExec = java.util.concurrent.Executors.newFixedThreadPool(8);
            java.util.List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
            for (String nick : needAvatar) {
                futures.add(poolExec.submit(() -> {
                    String oldPath = db.profile(nick)[5];
                    String avatar = devAvatarFile(nick, nick.hashCode());
                    if (!avatar.isEmpty() && !avatar.equals(oldPath)) {
                        db.devSetBotAvatar(nick, avatar);
                        synchronized (avatarPathCache) { avatarPathCache.put(nick, avatar); }
                        synchronized (bitmapCache) { bitmapCache.remove(oldPath); }
                    }
                    return null;
                }));
            }
            for (java.util.concurrent.Future<?> f : futures) { try { f.get(20, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) {} }
            poolExec.shutdownNow();
        }
        return bots;
    }

    String devPick(java.util.Random rnd, String[] arr) { return arr[rnd.nextInt(arr.length)]; }
    String devShortTitle(Post p) {
        String t = p.title == null ? "" : p.title.trim();
        if (t.length() > 14) t = t.substring(0, 14) + "…";
        return t;
    }
    // v115 评论生成：先分析帖子标题/正文/标签/板块，评论必须锚定具体内容，不再通用套话乱回。
    // 语气真人网感：热梗自然穿插一部分，不是每条都堆梗。
    String devCleanText(String t) {
        if (t == null) return "";
        return t.replaceAll("https?://\\S+", " ").replaceAll("[#＃]", "")
            .replaceAll("\\s+", " ").trim();
    }
    java.util.List<String> devClauses(String t) {
        java.util.List<String> out = new ArrayList<>();
        for (String c : devCleanText(t).split("[，。！？；、,.!?;:\\n~～…]+")) {
            String x = c.trim();
            if (x.length() >= 3) out.add(x);
        }
        return out;
    }
    static final String[] DEV_TOPIC_WORDS = {
        "室友", "宿舍", "社团活动", "比赛", "演出", "展览", "摩天轮", "着火", "火灾", "冒烟",
        "社团", "招新", "报名", "面试", "骑行", "自行车", "江边", "跑步", "夜跑", "食堂", "小吃",
        "奶茶", "小吃", "考试", "期末", "复习", "课程", "作业", "实验", "课程设计", "资料",
        "app", "App", "软件", "代码", "编程", "开发", "游戏", "开黑", "上分", "表白", "喜欢",
        "对象", "下雨", "天气", "照片", "视频", "教材", "课本", "耳机", "手机", "电脑", "键盘", "鼠标",
        "校园卡", "钥匙", "雨伞", "钱包", "身份证", "快递", "外卖", "图书馆", "教室", "操场", "早八",
        "熬夜", "睡觉", "起床", "上课", "老师", "辅导员", "学长", "学姐", "新生", "军训", "放假", "回家",
        "火车", "高铁", "地铁", "公交", "打车", "兼职", "实习", "考研", "考公", "四级", "六级", "英语",
        "篮球", "足球", "羽毛球", "乒乓球", "健身", "减肥", "猫", "狗", "宠物", "花", "夕阳", "晚霞"
    };
    java.util.List<String> devTopicWords(Post p) {
        String all = devCleanText((p.title == null ? "" : p.title) + " " + (p.body == null ? "" : p.body)
            + " " + (p.tags == null ? "" : p.tags));
        java.util.List<String> out = new ArrayList<>();
        for (String w : DEV_TOPIC_WORDS) if (all.contains(w) && !out.contains(w)) out.add(w);
        // 标签本身也是话题锚点
        for (String t : parseTags(p.tags == null ? "" : p.tags).split(",")) {
            String x = t.trim();
            if (x.length() >= 2 && x.length() <= 8 && !out.contains(x)) out.add(x);
        }
        return out;
    }
    String devKeyPhrase(Post p) {
        java.util.List<String> words = devTopicWords(p);
        java.util.List<String> clauses = new ArrayList<>();
        clauses.addAll(devClauses(p.title == null ? "" : p.title));
        clauses.addAll(devClauses(p.body == null ? "" : p.body));
        String best = ""; int bestScore = -1;
        for (String c : clauses) {
            if (c.length() > 26) continue;
            int score = 0;
            for (String w : words) if (c.contains(w)) score += 3;
            if (c.length() >= 5 && c.length() <= 16) score += 2;
            if (c.matches(".*\\d.*")) score += 1;
            if (score > bestScore) { bestScore = score; best = c; }
        }
        if (best.isEmpty()) best = devCleanText(p.title == null ? "" : p.title);
        if (best.length() > 20) best = best.substring(0, 20) + "…";
        return best;
    }
    String devAnchor(Post p, java.util.Random rnd) {
        java.util.List<String> words = devTopicWords(p);
        if (!words.isEmpty()) return words.get(rnd.nextInt(Math.min(words.size(), 4)));
        String key = devKeyPhrase(p);
        return key.length() > 8 ? key.substring(0, 8) : key;
    }
    boolean devHas(Post p, String... keys) {
        String all = devCleanText((p.title == null ? "" : p.title) + " " + (p.body == null ? "" : p.body)
            + " " + (p.tags == null ? "" : p.tags));
        for (String k : keys) if (all.contains(k)) return true;
        return false;
    }
    // v116 归一化去重：去标点/空格/表情后比较，模板句换个标点也算重复；
    // 前缀键再拦「开头一模一样」的近重复（如多条都以同一句式开头）。
    String devNormText(String t) {
        if (t == null) return "";
        return t.toLowerCase(java.util.Locale.CHINA)
            .replaceAll("[\\s，。！？；、,.!?;:~～…·「」『』“”\"\\'\\[\\]（）()#＃@]+", "")
            .replaceAll("[^\\p{L}\\p{N}]", "");
    }
    String devPrefixKey(String t) {
        String n = devNormText(t);
        return n.length() <= 9 ? n : n.substring(0, 9);
    }
    boolean devFresh(String cand, java.util.Set<String> usedNorm, java.util.Set<String> usedPrefix) {
        return cand != null && !cand.trim().isEmpty()
            && !usedNorm.contains(devNormText(cand)) && !usedPrefix.contains(devPrefixKey(cand));
    }
    String devPickFresh(java.util.List<String> pool, java.util.Random rnd,
                        java.util.Set<String> usedNorm, java.util.Set<String> usedPrefix) {
        java.util.List<String> copy = new ArrayList<>(pool);
        java.util.Collections.shuffle(copy, rnd);
        for (String c : copy) if (devFresh(c, usedNorm, usedPrefix)) return c;
        return null;
    }
    // 池子用完后的组合生成：帖子自己的分句 × 锚点 × 句式，内容仍紧扣原文且组合量足够大
    String devComboComment(Post p, java.util.Random rnd,
                           java.util.Set<String> usedNorm, java.util.Set<String> usedPrefix) {
        java.util.List<String> clauses = new ArrayList<>();
        clauses.addAll(devClauses(p.title == null ? "" : p.title));
        clauses.addAll(devClauses(p.body == null ? "" : p.body));
        for (String t : parseTags(p.tags == null ? "" : p.tags).split(",")) {
            String x = t.trim(); if (x.length() >= 2) clauses.add(x);
        }
        if (clauses.isEmpty()) clauses.add(devCleanText(p.title == null ? "这篇" : p.title));
        java.util.List<String> words = devTopicWords(p);
        if (words.isEmpty()) words.add(devAnchor(p, rnd));
        String[] frames = {
            "「%s」这点我有点好奇，%s后面是咋发展的",
            "光看「%s」就知道这事不简单，%s这块展开讲讲",
            "我比较在意「%s」，%s具体是啥情况",
            "「%s」——%s这事我之前也碰到过类似的",
            "楼主说的「%s」，%s这部分我完全能代入",
            "就冲「%s」点进来的，%s果然有后续可看",
            "「%s」这个细节绝了，%s这块拿捏得死死的",
            "有没有人跟我一样先注意到「%s」的，%s这点太真实了",
            "「%s」我反复看了两遍，%s这事越想越有意思",
            "关于「%s」，%s这块楼主再补充两句呗",
            "「%s」这句一出来，%s的画面感直接拉满",
            "我先站「%s」这边，%s这事楼主说得在理"
        };
        java.util.List<String> combos = new ArrayList<>();
        for (String c : clauses) {
            String cc = c.length() > 22 ? c.substring(0, 22) + "…" : c;
            for (String w : words) for (String f : frames) combos.add(String.format(f, cc, w));
        }
        String pick = devPickFresh(combos, rnd, usedNorm, usedPrefix);
        if (pick != null) return pick;
        // 极端兜底（评论数接近上限且帖子内容极短）：分句+锚点+不同追问组合
        String[] asks = {"后来呢", "有后续吗", "具体说说", "在哪发生的", "什么时候的事", "还有照片吗", "当时啥反应", "最后咋解决的"};
        for (int i = 0; i < 200; i++) {
            String c = clauses.get(rnd.nextInt(clauses.size()));
            String cand = "「" + (c.length() > 22 ? c.substring(0, 22) + "…" : c) + "」，"
                + words.get(rnd.nextInt(words.size())) + "这事" + asks[rnd.nextInt(asks.length)];
            if (devFresh(cand, usedNorm, usedPrefix)) return cand;
        }
        return "「" + devKeyPhrase(p) + "」这篇我先收藏了";
    }
    String devCommentText(Post p, java.util.Random rnd) {
        return devCommentText(p, rnd, new java.util.HashSet<>(), new java.util.HashSet<>());
    }
    String devCommentText(Post p, java.util.Random rnd,
                          java.util.Set<String> usedNorm, java.util.Set<String> usedPrefix) {
        String kind = p.kind == null ? "" : p.kind;
        String key = devKeyPhrase(p);
        String anchor = devAnchor(p, rnd);
        String title = devCleanText(p.title == null ? "" : p.title);
        String loc = p.location == null ? "" : p.location.trim();
        String price = p.price == null ? "" : p.price.trim();
        boolean isQuestion = title.contains("？") || title.contains("?") || devHas(p, "怎么", "为什么", "有没有", "能不能", "求", "怎么办", "吗");
        java.util.List<String> pool = new ArrayList<>();

        // 板块专属：锚定要卖/要找/捡到/求助的具体东西
        if ("二手交易".equals(kind)) {
            pool.addAll(java.util.Arrays.asList(
                "这个" + anchor + "还在吗" + (price.isEmpty() ? "" : "，" + price + "这个价我觉得可以"),
                anchor + "成色怎么样，有没有磕碰或者暗病",
                "可以自提吗" + (loc.isEmpty() ? "，我就在附近宿舍" : "，" + loc + "离我宿舍不远"),
                "蹲一下" + anchor + "，等我问问室友要不要一起拼",
                "学生党预算有限，" + anchor + "能小刀一点吗",
                "图片看着挺新的，" + anchor + "实物和图一样吗",
                "还在的话私我，今晚就能去拿这个" + anchor,
                "这个价出" + anchor + "确实香，帮顶一下"));
        } else if ("寻物启事".equals(kind)) {
            pool.addAll(java.util.Arrays.asList(
                "帮顶，希望" + anchor + "早点找回来",
                "最后一次见到" + anchor + "是在哪，我帮你留意一下" + (loc.isEmpty() ? "" : "，尤其是" + loc + "附近"),
                "去失物招领处和宿管阿姨那问问，" + anchor + "说不定有人交过去了",
                "我帮你转发到我们班群了，找" + anchor + "的人多力量大",
                "建议回去翻翻教室抽屉和图书馆座位，" + anchor + "最容易落那种地方",
                "蹲个后续，" + anchor + "找到了记得回来报平安",
                "我昨天好像在食堂附近见过类似的" + anchor + "，不确定是不是你的"));
        } else if ("失物招领".equals(kind)) {
            pool.addAll(java.util.Arrays.asList(
                "好人一生平安，失主快来认领这个" + anchor,
                "我好像知道这个" + anchor + "是谁的，我去问问他",
                "建议先交宿管阿姨保管，失主找" + anchor + "一般先问那里",
                "我转发到年级群了，希望丢" + anchor + "的同学能刷到",
                "特征写得挺清楚，失主看到" + anchor + "一眼就能认出来",
                "蹲一个失主，" + anchor + "物归原主了记得说一声"));
        } else if ("互助求助".equals(kind)) {
            pool.addAll(java.util.Arrays.asList(
                "同问，关于" + anchor + "我也卡了好久了",
                "蹲一个靠谱答案，" + anchor + "这事我也想知道",
                "我之前处理过" + anchor + "类似的，私你说细节",
                "建议先问学长学姐，" + anchor + "这种他们经验多",
                "帮顶，希望有懂" + anchor + "的大佬来解答",
                "可以去教务处/辅导员那问问，" + anchor + "这种一般都会给说法"));
        }

        // 话题专属：按帖子真实内容聊
        if (devHas(p, "室友", "宿舍")) pool.addAll(java.util.Arrays.asList(
            "哈哈哈你们宿舍也太有节目了，" + key + "我能笑一晚上",
            "谁懂啊，室友这种生物真的每天都有新剧情",
            "我室友要是这样，我当场就绷不住了",
            "后续呢后续呢，" + anchor + "最后怎么样了",
            "建议你们宿舍出个连续剧，我追定了",
            "笑死，这不就是我们宿舍的日常吗",
            "家人们谁懂，宿舍生活主打一个出其不意",
            "你室友看到这帖子了吗，别被他刷到了哈哈哈"));
        if (devHas(p, "社团活动", "比赛", "演出", "展览")) pool.addAll(java.util.Arrays.asList(
            "现场氛围也太好了吧，这波我给满分",
            "哈哈哈" + key + "，标题一下就把我吸引进来了",
            "下次还有这种活动记得喊我，先混个脸熟",
            "活动前记得检查，我在评论区给你打气",
            "这活动听着就很有意思，带带我",
            "稳了稳了，这波直接上大分"));
        if (devHas(p, "摩天轮", "着火", "火灾", "冒烟", "爆炸")) pool.addAll(java.util.Arrays.asList(
            "我天，摩天轮着火也太吓人了，上面没人吧",
            "看得我汗流浃背了，希望人都没事",
            "这火势看着不小，消防到了吗",
            "好吓人，刷到的时候我都愣住了",
            "后续怎么样了，火灭了吗",
            "这种事真希望是假的，大家注意安全啊"));
        if (devHas(p, "app", "App", "软件", "代码", "编程", "开发")) pool.addAll(java.util.Arrays.asList(
            "自己做的app？这动手能力我直接respect",
            "界面看着挺清爽的，这种小工具确实好用",
            "大佬带带我，我代码还停留在hello world",
            "能自己做出来已经赢过大多数人了，上大分",
            "这个app要是上架了记得踢我一下，我去下载",
            "这个" + anchor + "的细节做得可以啊，不像随手练的",
            "计算机专业的排面，这波拿捏了"));
        if (devHas(p, "社团", "招新", "报名", "面试")) pool.addAll(java.util.Arrays.asList(
            "招新到什么时候啊，现在报名还来得及吗",
            "需要面试吗，社恐人士有点慌",
            "大一新生可以报吗，想找个组织",
            "这个社团平时活动多吗，会不会很占用时间",
            "已经填表了，蹲一个通过通知",
            "学长学姐人怎么样，好相处吗"));
        if (devHas(p, "骑行", "自行车", "江边", "跑步", "夜跑")) pool.addAll(java.util.Arrays.asList(
            "江边骑行也太舒服了，风景肯定绝了",
            "下次带我一个，我车都快落灰了",
            "这路线多长啊，新手能跟上吗",
            "傍晚去刚好，不晒还能看晚霞",
            "运动完吃顿好的，这" + anchor + "的日子美滋滋"));
        if (devHas(p, "考试", "期末", "复习", "课程", "作业", "实验")) pool.addAll(java.util.Arrays.asList(
            "期末周的痛谁懂啊，我也还没开始复习",
            "卷不动了真的，先收藏起来考前抱佛脚",
            "有没有复习资料分享一下，救救孩子",
            "这门课老师划重点了吗，蹲一个",
            "精神状态良好，就是" + anchor + "学不进去哈哈哈",
            "一起去图书馆攻" + anchor + "吧，互相监督别玩手机"));
        if (devHas(p, "食堂", "小吃", "奶茶", "热汤", "好吃", "外卖")) pool.addAll(java.util.Arrays.asList(
            "看饿了，这就去食堂找同款" + anchor + "干饭",
            "食堂小吃yyds，加辣才是灵魂",
            "哪家店啊，求个地址我也去尝尝",
            "干饭人干饭魂，" + anchor + "这帖子太下饭了",
            "奶茶三分糖去冰，我的固定搭配"));
        if (devHas(p, "游戏", "开黑", "上分")) pool.addAll(java.util.Arrays.asList(
            "开黑带我一个，我主打一个听指挥",
            "上分之路太难了，连跪三把破防了",
            "这操作秀啊，录下来我学习一下",
            "今晚宿舍开黑吗，缺人不"));
        if (devHas(p, "表白", "喜欢", "对象")) pool.addAll(java.util.Arrays.asList(
            "哇哦，" + anchor + "这是要成了的节奏啊",
            "蹲一个后续，希望有好结果",
            "勇敢的人先享受世界，冲就完了",
            "这" + anchor + "也太甜了，磕到了磕到了"));
        if (devHas(p, "猫", "狗", "宠物")) pool.addAll(java.util.Arrays.asList(
            "这个" + anchor + "好可爱，心都化了",
            "这是学校里的猫学长吗，经常能见到",
            "想rua这个" + anchor + "，太治愈了",
            "这个" + anchor + "看起来好乖，一点都不怕人"));

        // 通用但锚定标题/关键句：每条都带帖子具体内容
        if (!key.isEmpty()) pool.addAll(java.util.Arrays.asList(
            "「" + key + "」哈哈哈，我刷到的时候直接笑出声",
            "看到「" + key + "」我立马点进来了，没失望",
            "楼主这个「" + key + "」写得也太真实了",
            "「" + key + "」这不就是我昨天的经历吗，谁懂啊",
            "本来划过去了，又回来把「" + key + "」看完了",
            "冲着「" + key + "」来的，果然有东西",
            "「" + key + "」建议发宿舍群，全员围观",
            "关于" + anchor + "，我有话说：太真实了",
            anchor + "这事我深有体会，楼主说到点子上了",
            "蹲一个" + anchor + "的后续，别鸽了楼主",
            "我室友刚给我看这个" + anchor + "，笑死我了",
            "这" + anchor + "的帖子怎么现在才推给我"));
        if (isQuestion && !key.isEmpty()) pool.addAll(java.util.Arrays.asList(
            "同问「" + key + "」，蹲一个懂的人",
            "这个问题我也想知道，楼主有答案了踢我一下",
            "关于" + anchor + "，我先蹲为敬",
            "有没有经历过的来说说" + anchor + "到底咋样"));

        // v116 先从候选池挑帖内没出现过的；池子耗尽走分句组合，不再靠加后缀凑不重复
        String s = devPickFresh(pool, rnd, usedNorm, usedPrefix);
        if (s == null) s = devComboComment(p, rnd, usedNorm, usedPrefix);
        // 长短不一：一部分评论再带一句帖子里的具体细节
        if (rnd.nextInt(100) < 26) {
            java.util.List<String> clauses = new ArrayList<>();
            clauses.addAll(devClauses(p.body == null ? "" : p.body));
            clauses.addAll(devClauses(p.title == null ? "" : p.title));
            java.util.Collections.shuffle(clauses, rnd);
            for (String c : clauses) {
                if (c.length() < 4 || c.length() > 24 || s.contains(c)) continue;
                String extra = devPick(rnd, new String[]{
                    "，尤其是「" + c + "」这点", "，光「" + c + "」就够我看半天了",
                    "，楼主提到「" + c + "」的时候我直接代入了", "，顺带问一句「" + c + "」后来咋样了"});
                if (devFresh(s + extra, usedNorm, usedPrefix)) { s = s + extra; break; }
            }
        }
        // 热梗/表情只少量穿插，不是每条都堆
        int tail = rnd.nextInt(100);
        if (tail < 10) s += devPick(rnd, new String[]{"，谁懂啊", "，绷不住了", "，笑死", "，绝了", "，上大分"});
        else if (tail < 17) s += devPick(rnd, new String[]{" 😂", " 🤣", " 👀", " 🥹"});
        else if (tail < 30 && !s.endsWith("。") && !s.endsWith("！") && !s.endsWith("？") && !s.endsWith("吗"))
            s += devPick(rnd, new String[]{"。", "！", "～"});
        if (!devFresh(s, usedNorm, usedPrefix)) s = devComboComment(p, rnd, usedNorm, usedPrefix);
        return s;
    }
    String devReplyText(Post p, String parentBody, java.util.Random rnd) {
        return devReplyText(p, parentBody, rnd, new java.util.HashSet<>(), new java.util.HashSet<>());
    }
    String devReplyText(Post p, String parentBody, java.util.Random rnd,
                        java.util.Set<String> usedNorm, java.util.Set<String> usedPrefix) {
        String parent = devCleanText(parentBody == null ? "" : parentBody);
        java.util.List<String> clauses = devClauses(parent);
        String pk = clauses.isEmpty() ? parent : clauses.get(0);
        if (pk.length() > 16) pk = pk.substring(0, 16) + "…";
        String anchor = devAnchor(p, rnd);
        boolean parentQuestion = parent.contains("？") || parent.contains("?") || parent.contains("吗") || parent.contains("怎么");
        java.util.List<String> pool = new ArrayList<>();
        if (parentQuestion) pool.addAll(java.util.Arrays.asList(
            "同问，我也想知道" + anchor + "这个",
            "蹲一个答案，我也卡在这了",
            "我觉得可以先问问楼主，他应该最清楚",
            "这个问题问得好，我也好奇"));
        if (!pk.isEmpty()) pool.addAll(java.util.Arrays.asList(
            "对对对，「" + pk + "」太真实了",
            "哈哈哈你这句「" + pk + "」我直接笑喷",
            "你说到点子上了，" + anchor + "就是这么回事",
            "我刚想这么说就被你抢先了",
            "确实，我昨天还跟室友聊" + anchor + "来着",
            "+1，完全同意你说的",
            "哈哈哈哈你这个角度绝了",
            "是吧是吧，我也觉得" + anchor + "是这样",
            "这话我爱听，顶你上去",
            "真实住了，谁懂啊",
            "有道理，学到了学到了",
            "你这么一说我想起来了，我也经历过" + anchor,
            "同道中人啊，握手",
            "这评论比帖子还精彩哈哈哈",
            "我站你这边，这波分析到位了"));
        // v116 楼中回复同样帖内去重；池子耗尽时紧扣父评论原句组合
        String s = devPickFresh(pool, rnd, usedNorm, usedPrefix);
        if (s == null) {
            String[] frames = {
                "你说的「%s」我深有同感，%s这事确实是这样",
                "「%s」这句说到我心坎里了，%s这块我站你",
                "哈哈「%s」，%s这事被你总结到位了",
                "对，「%s」，我刚还跟室友聊%s来着",
                "「%s」——%s这事你比楼主还会说",
                "同意「%s」，%s这点我也经历过"
            };
            java.util.List<String> combos = new ArrayList<>();
            for (String f : frames) combos.add(String.format(f, pk, anchor));
            s = devPickFresh(combos, rnd, usedNorm, usedPrefix);
            if (s == null) s = devComboComment(p, rnd, usedNorm, usedPrefix);
        }
        int tail = rnd.nextInt(100);
        if (tail < 9) s += devPick(rnd, new String[]{"，笑死", "，绷不住了", "，绝了"});
        else if (tail < 15) s += devPick(rnd, new String[]{" 😂", " 🤣", " 👀"});
        if (!devFresh(s, usedNorm, usedPrefix)) s = devComboComment(p, rnd, usedNorm, usedPrefix);
        return s;
    }

    // v116 修复旧模拟评论：按帖子内容重写、帖内严格去重、作者不连排
    void devRenameBotsToNetNames(java.util.Random rnd) {
        // v116 只改真实姓名式旧名（如批量生成的真实姓名式名字），自然网名保留；改名同步全部引用
        for (String old : db.devBotNicks()) {
            if (!devLooksLikeRealName(old)) continue;
            String fresh = devFreshBotNick(rnd, db.devBotNicks());
            if (fresh == null) continue;
            db.devRenameBot(old, fresh);
            String path = avatarPathCache.remove(old);
            if (path != null) avatarPathCache.put(fresh, path);
        }
    }
    // v116 单帖修复：旧模拟评论全部按当前标题/正文/标签重写，
    // 与帖内真人评论一起归一化去重，作者轮换不连排、不回自己楼。
    boolean devRepairPost(Post p) {
        java.util.List<Comment> all = db.devAllComments(p.id);
        boolean hasBot = false;
        for (Comment c : all) if (c.devBot) { hasBot = true; break; }
        if (!hasBot) return false;
        List<String> bots = new ArrayList<>(db.devBotNicks());
        // v116 同一帖子内不重名：机器人不够时先补资料（头像后台联网再换，不阻塞打开帖子）
        int botComments = 0;
        for (Comment c : all) if (c.devBot) botComments++;
        if (bots.size() < Math.min(botComments, 240)) {
            java.util.Random brnd = new java.util.Random(p.id * 31L + 116L);
            String[] bios = {"示例大学在读，日常摸鱼", "喜欢拍照和干饭", "早八人，早八魂", "图书馆和操场两点一线",
                "爱打球，也爱熬夜", "示例城市本地人，欢迎来玩", "正在努力不挂科", "奶茶三分糖去冰"};
            int guard = 0;
            while (bots.size() < Math.min(botComments, 240) && guard++ < 600) {
                String nick = devFreshBotNick(brnd, bots);
                if (nick == null) break;
                String uid;
                do { uid = "" + (100000 + brnd.nextInt(900000)); } while (db.devUidTaken(uid));
                db.devEnsureBotProfile(nick, brnd.nextBoolean() ? "男" : "女",
                    "" + (18 + brnd.nextInt(6)), uid, bios[brnd.nextInt(bios.length)], "");
                bots.add(nick);
            }
        }
        java.util.Set<String> usedNorm = new java.util.HashSet<>();
        java.util.Set<String> usedPrefix = new java.util.HashSet<>();
        for (Comment c : all) if (!c.devBot) {
            usedNorm.add(devNormText(c.body));
            usedPrefix.add(devPrefixKey(c.body));
        }
        java.util.Map<Long, String> bodyById = new HashMap<>();
        java.util.Map<Long, String> authorById = new HashMap<>();
        String prevNick = "";
        java.util.Set<String> usedAuthors = new java.util.HashSet<>();
        int botCursor = Math.abs((int) (p.id % Math.max(1, bots.size())));
        boolean changed = false;
        for (Comment c : all) {
            if (!c.devBot) { bodyById.put(c.id, c.body); authorById.put(c.id, c.author); prevNick = c.author; continue; }
            java.util.Random crnd = new java.util.Random(p.id * 1000003L + c.id * 97L + 116L);
            String parentBody = c.parent > 0 ? bodyById.get(c.parent) : null;
            String parentAuthor = c.parent > 0 ? authorById.get(c.parent) : null;
            String body = parentBody != null
                ? devReplyText(p, parentBody, crnd, usedNorm, usedPrefix)
                : devCommentText(p, crnd, usedNorm, usedPrefix);
            usedNorm.add(devNormText(body));
            usedPrefix.add(devPrefixKey(body));
            // 作者：与上一条或父评论作者相同就换下一个机器人，避免同名连排/自问自答
            String nick = c.author;
            if (usedAuthors.contains(nick) || nick.equals(prevNick) || nick.equals(parentAuthor)
                    || devLooksLikeRealName(nick)) {
                String found = null;
                for (int k = 0; k < bots.size(); k++) {
                    String cand = bots.get((botCursor + k) % bots.size());
                    if (!usedAuthors.contains(cand) && !cand.equals(prevNick) && !cand.equals(parentAuthor)
                            && !devLooksLikeRealName(cand)) { found = cand; botCursor += k + 1; break; }
                }
                if (found != null) nick = found;
            }
            usedAuthors.add(nick);
            String replyTo = parentAuthor == null ? "" : parentAuthor;
            if (!body.equals(c.body)) { db.devUpdateCommentBody(c.id, body); changed = true; }
            if (!nick.equals(c.author) || !replyTo.equals(c.replyTo == null ? "" : c.replyTo)) {
                db.devUpdateCommentAuthor(c.id, nick, replyTo); changed = true;
            }
            bodyById.put(c.id, body);
            authorById.put(c.id, nick);
            prevNick = nick;
        }
        return changed;
    }
    boolean devRepairBots() {
        java.util.Random rnd = new java.util.Random(116116L);
        int botCount = db.devBotNicks().size();
        if (botCount == 0) return false;
        devEnsureBots(botCount, rnd);
        boolean changed = false;
        for (Post p : db.allPostsForDev()) {
            if (devRepairPost(p)) changed = true;
            prefs.edit().putBoolean("dev_repair_v116_post_" + p.id, true).apply();
        }
        return changed;
    }

    // v116 头像：联网随机抓真实照片感头像缓存本地，类型混排像微信/抖音头像——
    // 真人生活照（randomuser/pravatar 公开头像源）、宠物（cataas/placedog/dog.ceo）、
    // 风景/美食/物件（picsum 照片、coffee）、动漫插画（dicebear）。
    // 不抓私人微信/抖音账号头像。没网返回空，调用方保留旧头像下次再换，不回退绘制图标。
    String devAvatarFile(String nick, int seed) {
        try {
            java.io.File dir = new java.io.File(getFilesDir(), "dev_avatars");
            if (!dir.exists()) dir.mkdirs();
            int h = Math.abs((nick + "#" + seed).hashCode());
            java.io.File f = new java.io.File(dir, "av_" + h + "_v116.jpg");
            if (f.exists() && f.length() > 0) return f.getAbsolutePath();
            String seedStr = h + "";
            java.util.List<String> urls = new ArrayList<>();
            int style = h % 10;
            if (style <= 1) { // 真人生活照
                urls.add("https://randomuser.me/api/portraits/" + (h % 2 == 0 ? "women" : "men") + "/" + (h % 100) + ".jpg");
                urls.add("https://i.pravatar.cc/256?img=" + (1 + h % 70));
            } else if (style == 2) { // 真人生活照（另一源）
                urls.add("https://i.pravatar.cc/256?img=" + (1 + h % 70));
                urls.add("https://randomuser.me/api/portraits/" + (h % 2 == 0 ? "men" : "women") + "/" + ((h / 7) % 100) + ".jpg");
            } else if (style == 3) { // 宠物·猫
                urls.add("https://cataas.com/cat?type=square&width=256&r=" + seedStr);
                urls.add("https://placedog.net/256/256?id=" + (1 + h % 50));
            } else if (style == 4) { // 宠物·狗
                urls.add("https://placedog.net/256/256?id=" + (1 + h % 50));
                urls.add("https://dog.ceo/api/breeds/image/random");
            } else if (style == 5) { // 风景
                int[] ids = {1015, 1016, 1018, 1043, 1044, 1053, 1069, 1081, 110, 164, 274, 392};
                urls.add("https://picsum.photos/id/" + ids[h % ids.length] + "/256/256");
                urls.add("https://picsum.photos/seed/" + seedStr + "/256/256");
            } else if (style == 6) { // 美食
                int[] ids = {292, 425, 431, 493, 1025, 1060, 1080, 835};
                urls.add("https://picsum.photos/id/" + ids[h % ids.length] + "/256/256");
                urls.add("https://coffee.alexflipnote.dev/random.json");
            } else if (style == 7) { // 动漫/插画
                urls.add("https://api.dicebear.com/9.x/adventurer/png?seed=" + seedStr + "&size=256");
                urls.add("https://api.dicebear.com/9.x/personas/png?seed=" + seedStr + "&size=256");
            } else if (style == 8) { // 物件/日常照片
                urls.add("https://picsum.photos/seed/" + seedStr + "obj/256/256");
                urls.add("https://picsum.photos/seed/" + seedStr + "x/256/256");
            } else { // 真人生活照
                urls.add("https://randomuser.me/api/portraits/" + (h % 2 == 0 ? "women" : "men") + "/" + ((h / 13) % 100) + ".jpg");
                urls.add("https://i.pravatar.cc/256?img=" + (1 + (h / 11) % 70));
            }
            urls.add("https://picsum.photos/seed/" + seedStr + "y/256/256");
            for (String url : urls) {
                Bitmap bm = devDownloadAvatar(url);
                if (bm == null) continue;
                int side = Math.min(bm.getWidth(), bm.getHeight());
                if (side < 64) continue;
                Bitmap square = Bitmap.createBitmap(bm,
                    (bm.getWidth() - side) / 2, (bm.getHeight() - side) / 2, side, side);
                Bitmap scaled = Bitmap.createScaledBitmap(square, 256, 256, true);
                java.io.FileOutputStream out = new java.io.FileOutputStream(f);
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, out);
                out.close();
                return f.getAbsolutePath();
            }
        } catch (Exception ignored) {}
        return ""; // 没网保留旧头像，下次联网再换
    }
    Bitmap devDownloadAvatar(String url) {
        java.net.HttpURLConnection conn = null;
        try {
            conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            conn.setConnectTimeout(3000); conn.setReadTimeout(6000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) CampusForum");
            conn.setRequestProperty("Accept", "image/jpeg,image/png,image/webp,image/*");
            if (conn.getResponseCode() / 100 != 2) return null;
            String type = conn.getContentType() == null ? "" : conn.getContentType().toLowerCase(java.util.Locale.ROOT);
            java.io.InputStream in = conn.getInputStream();
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[8192]; int n;
            while ((n = in.read(chunk)) > 0) { buf.write(chunk, 0, n); if (buf.size() > 4 * 1024 * 1024) break; }
            in.close();
            byte[] bytes = buf.toByteArray();
            if (type.contains("json") || (bytes.length > 0 && bytes[0] == '{')) {
                // dog.ceo 返回 JSON，取出图片地址再下
                String json = new String(bytes, "UTF-8");
                int i = json.indexOf("https://");
                if (i < 0) return null;
                int j = json.indexOf('"', i);
                if (j < 0) return null;
                return devDownloadAvatar(json.substring(i, j).replace("\\/", "/"));
            }
            Bitmap bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bm == null || bm.getWidth() < 64 || bm.getHeight() < 64) return null;
            return bm;
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
    // 本地绘制头像（离线兜底）：卡通人物/动漫/宠物/风景/美食/花卉
    String devDrawAvatarFile(String nick, int seed) {
        try {
            java.io.File dir = new java.io.File(getFilesDir(), "dev_avatars");
            if (!dir.exists()) dir.mkdirs();
            java.io.File f = new java.io.File(dir, "av_" + Math.abs((nick + seed).hashCode()) + ".jpg");
            if (f.exists() && f.length() > 0) return f.getAbsolutePath();
            int S = 256;
            Bitmap bm = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bm);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            java.util.Random rnd = new java.util.Random(seed * 31L + nick.hashCode());
            int[][] bgs = {{0xFFFFD9A0,0xFFFF9A8B},{0xFFA8E6CF,0xFF88D8B0},{0xFFB8D8F8,0xFF7FB2E5},
                {0xFFFBC2EB,0xFFA6C1EE},{0xFFFFE29F,0xFFFFA99F},{0xFFD4FC79,0xFF96E6A1},
                {0xFF84FAB0,0xFF8FD3F4},{0xFFF6D365,0xFFFDA085},{0xFFC2E9FB,0xFFA1C4FD},{0xFFFDCB82,0xFFD57EEB}};
            int[] bg = bgs[rnd.nextInt(bgs.length)];
            paint.setShader(new LinearGradient(0, 0, S, S, bg[0], bg[1], Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, S, S, paint);
            paint.setShader(null);
            // 背景小圆点装饰，像常用头像底图
            paint.setColor(0x33FFFFFF);
            for (int i = 0; i < 7; i++) cv.drawCircle(rnd.nextInt(S), rnd.nextInt(S), 8 + rnd.nextInt(22), paint);
            int style = Math.abs(seed) % 6;
            if (style == 0 || style == 4) devDrawPerson(cv, paint, S, rnd, style == 4);
            else if (style == 1) devDrawScenery(cv, paint, S, rnd);
            else if (style == 2) devDrawPet(cv, paint, S, rnd);
            else if (style == 3) devDrawFood(cv, paint, S, rnd);
            else devDrawFlower(cv, paint, S, rnd);
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            bm.compress(Bitmap.CompressFormat.JPEG, 88, out);
            out.close();
            return f.getAbsolutePath();
        } catch (Exception e) {
            return "";
        }
    }
    void devDrawPerson(Canvas cv, Paint paint, int S, java.util.Random rnd, boolean anime) {
        int[] skins = {0xFFFFE0BD, 0xFFF1C27D, 0xFFFFDBAC, 0xFFE8B88A};
        int[] hairs = anime
            ? new int[]{0xFF5B8DEF, 0xFFF28BB4, 0xFF8E6BC8, 0xFF3EC6B8, 0xFFF2A65A, 0xFF4A4A6A}
            : new int[]{0xFF2B2B2B, 0xFF4A3226, 0xFF6B4A2F, 0xFF1F1F1F, 0xFF8A5A3B};
        int[] clothes = {0xFF4A90D9, 0xFFE85D75, 0xFF3EC6B8, 0xFFF2A65A, 0xFF8E6BC8, 0xFF5BB85D, 0xFFF6F6F6, 0xFF3A3A4A};
        int skin = skins[rnd.nextInt(skins.length)];
        int hair = hairs[rnd.nextInt(hairs.length)];
        boolean longHair = rnd.nextBoolean();
        // 身体/衣服
        paint.setColor(clothes[rnd.nextInt(clothes.length)]);
        Path body = new Path();
        body.moveTo(S * 0.18f, S); body.quadTo(S * 0.22f, S * 0.74f, S * 0.5f, S * 0.72f);
        body.quadTo(S * 0.78f, S * 0.74f, S * 0.82f, S); body.close();
        cv.drawPath(body, paint);
        // 长发后层
        if (longHair) {
            paint.setColor(hair);
            cv.drawRoundRect(new RectF(S * 0.24f, S * 0.16f, S * 0.76f, S * 0.82f), S * 0.24f, S * 0.24f, paint);
        }
        // 脸
        paint.setColor(skin);
        cv.drawOval(new RectF(S * 0.30f, S * 0.20f, S * 0.70f, S * 0.66f), paint);
        // 头发前层（刘海）
        paint.setColor(hair);
        Path fringe = new Path();
        fringe.moveTo(S * 0.28f, S * 0.42f);
        fringe.quadTo(S * 0.26f, S * 0.14f, S * 0.5f, S * 0.13f);
        fringe.quadTo(S * 0.74f, S * 0.14f, S * 0.72f, S * 0.42f);
        fringe.quadTo(S * 0.62f, S * 0.30f, S * 0.5f, S * 0.33f);
        fringe.quadTo(S * 0.38f, S * 0.30f, S * 0.28f, S * 0.42f);
        fringe.close(); cv.drawPath(fringe, paint);
        if (anime) { // 呆毛
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(S * 0.02f); paint.setStrokeCap(Paint.Cap.ROUND);
            Path ahoge = new Path();
            ahoge.moveTo(S * 0.5f, S * 0.14f); ahoge.quadTo(S * 0.58f, S * 0.02f, S * 0.68f, S * 0.08f);
            cv.drawPath(ahoge, paint); paint.setStyle(Paint.Style.FILL);
        }
        // 眼睛
        float eyeY = S * 0.46f;
        if (anime) {
            for (float ex : new float[]{S * 0.42f, S * 0.58f}) {
                paint.setColor(0xFFFFFFFF);
                cv.drawOval(new RectF(ex - S * 0.045f, eyeY - S * 0.055f, ex + S * 0.045f, eyeY + S * 0.055f), paint);
                paint.setColor(hair);
                cv.drawOval(new RectF(ex - S * 0.032f, eyeY - S * 0.045f, ex + S * 0.032f, eyeY + S * 0.045f), paint);
                paint.setColor(0xFFFFFFFF);
                cv.drawCircle(ex + S * 0.012f, eyeY - S * 0.018f, S * 0.012f, paint);
            }
        } else {
            paint.setColor(0xFF2B2B2B);
            cv.drawOval(new RectF(S * 0.395f, eyeY - S * 0.022f, S * 0.445f, eyeY + S * 0.022f), paint);
            cv.drawOval(new RectF(S * 0.555f, eyeY - S * 0.022f, S * 0.605f, eyeY + S * 0.022f), paint);
            paint.setColor(0xFFFFFFFF);
            cv.drawCircle(S * 0.43f, eyeY - S * 0.008f, S * 0.008f, paint);
            cv.drawCircle(S * 0.59f, eyeY - S * 0.008f, S * 0.008f, paint);
        }
        // 腮红 + 嘴
        paint.setColor(0x55F28BB4);
        cv.drawOval(new RectF(S * 0.32f, S * 0.52f, S * 0.42f, S * 0.58f), paint);
        cv.drawOval(new RectF(S * 0.58f, S * 0.52f, S * 0.68f, S * 0.58f), paint);
        paint.setColor(0xFFC65D6B); paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(S * 0.016f); paint.setStrokeCap(Paint.Cap.ROUND);
        cv.drawArc(new RectF(S * 0.45f, S * 0.52f, S * 0.55f, S * 0.62f), 15, 150, false, paint);
        paint.setStyle(Paint.Style.FILL);
        if (rnd.nextInt(100) < 22) { // 眼镜
            paint.setColor(0xFF3A3A3A); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(S * 0.014f);
            cv.drawCircle(S * 0.42f, eyeY, S * 0.075f, paint);
            cv.drawCircle(S * 0.58f, eyeY, S * 0.075f, paint);
            cv.drawLine(S * 0.495f, eyeY, S * 0.505f, eyeY, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }
    void devDrawScenery(Canvas cv, Paint paint, int S, java.util.Random rnd) {
        paint.setColor(0xFFFFF3B0);
        cv.drawCircle(S * (0.22f + rnd.nextFloat() * 0.5f), S * 0.26f, S * 0.11f, paint);
        paint.setColor(0xAAFFFFFF);
        for (int i = 0; i < 3; i++) {
            float cx = S * (0.2f + rnd.nextFloat() * 0.6f), cy = S * (0.14f + rnd.nextFloat() * 0.2f);
            cv.drawOval(new RectF(cx - S * 0.13f, cy - S * 0.04f, cx + S * 0.13f, cy + S * 0.04f), paint);
            cv.drawOval(new RectF(cx - S * 0.07f, cy - S * 0.07f, cx + S * 0.07f, cy + S * 0.03f), paint);
        }
        int[] mts = {0xFF5B8C7A, 0xFF3E6B5C, 0xFF7FB069};
        for (int i = 0; i < 3; i++) {
            paint.setColor(mts[i % mts.length]);
            Path m = new Path();
            float base = S * (0.78f + i * 0.07f), peakX = S * (0.18f + i * 0.3f + rnd.nextFloat() * 0.1f);
            m.moveTo(-S * 0.1f, S); m.lineTo(peakX, base - S * 0.34f); m.lineTo(S * 1.1f, S); m.close();
            cv.drawPath(m, paint);
        }
        paint.setColor(0xFF2F5D46);
        for (int i = 0; i < 5; i++) {
            float tx = S * (0.1f + rnd.nextFloat() * 0.8f), ty = S * (0.8f + rnd.nextFloat() * 0.12f);
            Path tree = new Path();
            tree.moveTo(tx, ty - S * 0.13f); tree.lineTo(tx - S * 0.045f, ty); tree.lineTo(tx + S * 0.045f, ty); tree.close();
            cv.drawPath(tree, paint);
        }
    }
    void devDrawPet(Canvas cv, Paint paint, int S, java.util.Random rnd) {
        boolean cat = rnd.nextBoolean();
        int[] furs = {0xFFF2A65A, 0xFF8A8D93, 0xFFF6F6F6, 0xFF4A4A4A, 0xFFD9A066, 0xFFF2C14E};
        int fur = furs[rnd.nextInt(furs.length)];
        paint.setColor(fur);
        if (cat) {
            for (float ex : new float[]{S * 0.30f, S * 0.70f}) {
                Path ear = new Path();
                ear.moveTo(ex - S * 0.11f, S * 0.34f); ear.lineTo(ex, S * 0.12f); ear.lineTo(ex + S * 0.11f, S * 0.34f); ear.close();
                cv.drawPath(ear, paint);
                paint.setColor(0xFFF6B8C1);
                Path inner = new Path();
                inner.moveTo(ex - S * 0.055f, S * 0.31f); inner.lineTo(ex, S * 0.19f); inner.lineTo(ex + S * 0.055f, S * 0.31f); inner.close();
                cv.drawPath(inner, paint);
                paint.setColor(fur);
            }
        } else {
            paint.setColor(0xFFB07B4F);
            cv.drawOval(new RectF(S * 0.14f, S * 0.26f, S * 0.34f, S * 0.62f), paint);
            cv.drawOval(new RectF(S * 0.66f, S * 0.26f, S * 0.86f, S * 0.62f), paint);
            paint.setColor(fur);
        }
        cv.drawOval(new RectF(S * 0.20f, S * 0.24f, S * 0.80f, S * 0.82f), paint);
        paint.setColor(0xFFFFFFFF);
        cv.drawOval(new RectF(S * 0.36f, S * 0.56f, S * 0.64f, S * 0.80f), paint);
        paint.setColor(0xFF2B2B2B);
        cv.drawOval(new RectF(S * 0.35f, S * 0.44f, S * 0.43f, S * 0.54f), paint);
        cv.drawOval(new RectF(S * 0.57f, S * 0.44f, S * 0.65f, S * 0.54f), paint);
        paint.setColor(0xFFFFFFFF);
        cv.drawCircle(S * 0.405f, S * 0.47f, S * 0.012f, paint);
        cv.drawCircle(S * 0.625f, S * 0.47f, S * 0.012f, paint);
        paint.setColor(0xFFE88CA0);
        Path nose = new Path();
        nose.moveTo(S * 0.46f, S * 0.62f); nose.lineTo(S * 0.54f, S * 0.62f); nose.lineTo(S * 0.5f, S * 0.67f); nose.close();
        cv.drawPath(nose, paint);
        paint.setColor(0xFF8A8D93); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(S * 0.008f);
        if (cat) for (int i = -1; i <= 1; i++) {
            cv.drawLine(S * 0.34f, S * (0.64f + i * 0.03f), S * 0.16f, S * (0.62f + i * 0.045f), paint);
            cv.drawLine(S * 0.66f, S * (0.64f + i * 0.03f), S * 0.84f, S * (0.62f + i * 0.045f), paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }
    void devDrawFood(Canvas cv, Paint paint, int S, java.util.Random rnd) {
        // 奶茶杯（真人常用美食头像）
        paint.setColor(0xFFE85D75);
        Path straw = new Path();
        straw.moveTo(S * 0.56f, S * 0.30f); straw.lineTo(S * 0.68f, S * 0.08f);
        straw.lineTo(S * 0.76f, S * 0.11f); straw.lineTo(S * 0.63f, S * 0.32f); straw.close();
        cv.drawPath(straw, paint);
        int[] teas = {0xFFF2C894, 0xFFF6B8C1, 0xFFB5D99C, 0xFFD9B38C};
        paint.setColor(teas[rnd.nextInt(teas.length)]);
        Path cup = new Path();
        cup.moveTo(S * 0.28f, S * 0.30f); cup.lineTo(S * 0.72f, S * 0.30f);
        cup.lineTo(S * 0.66f, S * 0.88f); cup.quadTo(S * 0.5f, S * 0.92f, S * 0.34f, S * 0.88f); cup.close();
        cv.drawPath(cup, paint);
        paint.setColor(0xFFFFFFFF);
        cv.drawRoundRect(new RectF(S * 0.25f, S * 0.25f, S * 0.75f, S * 0.33f), S * 0.03f, S * 0.03f, paint);
        paint.setColor(0xFF4A3226);
        for (int i = 0; i < 8; i++)
            cv.drawCircle(S * (0.38f + rnd.nextFloat() * 0.24f), S * (0.76f + rnd.nextFloat() * 0.1f), S * 0.028f, paint);
        paint.setColor(0xFF2B2B2B);
        cv.drawOval(new RectF(S * 0.42f, S * 0.50f, S * 0.47f, S * 0.56f), paint);
        cv.drawOval(new RectF(S * 0.53f, S * 0.50f, S * 0.58f, S * 0.56f), paint);
        paint.setColor(0x55F28BB4);
        cv.drawOval(new RectF(S * 0.34f, S * 0.57f, S * 0.43f, S * 0.62f), paint);
        cv.drawOval(new RectF(S * 0.57f, S * 0.57f, S * 0.66f, S * 0.62f), paint);
        paint.setColor(0xFFC65D6B); paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(S * 0.014f); paint.setStrokeCap(Paint.Cap.ROUND);
        cv.drawArc(new RectF(S * 0.46f, S * 0.55f, S * 0.54f, S * 0.63f), 15, 150, false, paint);
        paint.setStyle(Paint.Style.FILL);
    }
    void devDrawFlower(Canvas cv, Paint paint, int S, java.util.Random rnd) {
        int[] petals = {0xFFF28BB4, 0xFFF6C453, 0xFFB388EB, 0xFFFF8FA3, 0xFF7FB2E5};
        int petal = petals[rnd.nextInt(petals.length)];
        paint.setColor(0xFF5BB85D);
        Path leaf = new Path();
        leaf.moveTo(S * 0.5f, S * 0.62f); leaf.quadTo(S * 0.78f, S * 0.66f, S * 0.82f, S * 0.9f);
        leaf.quadTo(S * 0.6f, S * 0.88f, S * 0.5f, S * 0.62f); leaf.close(); cv.drawPath(leaf, paint);
        Path leaf2 = new Path();
        leaf2.moveTo(S * 0.5f, S * 0.66f); leaf2.quadTo(S * 0.24f, S * 0.7f, S * 0.2f, S * 0.92f);
        leaf2.quadTo(S * 0.4f, S * 0.9f, S * 0.5f, S * 0.66f); leaf2.close(); cv.drawPath(leaf2, paint);
        paint.setColor(0xFF3E8E4F); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(S * 0.02f);
        cv.drawLine(S * 0.5f, S * 0.52f, S * 0.5f, S * 0.94f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(petal);
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            float cx = S * 0.5f + (float) Math.cos(a) * S * 0.17f;
            float cy = S * 0.38f + (float) Math.sin(a) * S * 0.17f;
            cv.drawOval(new RectF(cx - S * 0.11f, cy - S * 0.11f, cx + S * 0.11f, cy + S * 0.11f), paint);
        }
        paint.setColor(0xFFFFE29F);
        cv.drawCircle(S * 0.5f, S * 0.38f, S * 0.11f, paint);
        paint.setColor(0xFF2B2B2B);
        cv.drawCircle(S * 0.465f, S * 0.365f, S * 0.012f, paint);
        cv.drawCircle(S * 0.535f, S * 0.365f, S * 0.012f, paint);
        paint.setColor(0xFFC65D6B); paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(S * 0.012f); paint.setStrokeCap(Paint.Cap.ROUND);
        cv.drawArc(new RectF(S * 0.47f, S * 0.38f, S * 0.53f, S * 0.44f), 15, 150, false, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    View mineView() {
        // 我的页（网页版截图式）：大标题+副标题、白色资料卡、宿舍Beta卡、
        // 我的关注/粉丝一行胶囊、账号状态、申诉中心、分段胶囊+双列卡。无获赞行。
        LinearLayout page = col(); page.setPadding(dp(16), dp(18), dp(16), dp(110));
        page.addView(tv("我的", 30, INK, true));
        TextView sub = tv("宿舍 Beta · 四个人共用同一份数据", 15, SUB, false);
        sub.setPadding(0, dp(6), 0, dp(16)); page.addView(sub);
        if (!loggedIn()) {
            LinearLayout card = col();
            card.setBackground(roundStroke(CARD, 0xFFE1E8E1, 20)); card.setPadding(dp(18), dp(18), dp(18), dp(18));
            LinearLayout head = row(); head.setGravity(Gravity.TOP);
            head.addView(avatar("游", 60));
            LinearLayout cc = col(); cc.setPadding(dp(14), dp(2), 0, 0);
            cc.addView(tv("未登录", 19, INK, true));
            TextView s2 = tv("登录后发帖、评论、私信", 14, SUB, false); s2.setPadding(0, dp(3), 0, 0); cc.addView(s2);
            head.addView(cc); card.addView(head);
            TextView login = primaryBtn("邀请码注册 / 登录");
            LinearLayout.LayoutParams lp2 = lp(-1, -2); lp2.setMargins(0, dp(18), 0, 0); login.setLayoutParams(lp2);
            login.setOnClickListener(v -> showLogin()); card.addView(login);
            page.addView(card);
            return scroll(page);
        }
        String name = me();
        String[] prof = db.profile(name); // gender, age, uid, bio, birthday, avatar
        // 白色资料卡：上行头像+名字/ID+编辑资料，简介整卡宽度居中单独一行（不够才换行、每行居中）
        LinearLayout card = col();
        card.setBackground(roundStroke(CARD, 0xFFE1E8E1, 20)); card.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout cardTop = row(); cardTop.setGravity(Gravity.CENTER_VERTICAL);
        View mineAvatar = avatar(name, 52);
        mineAvatar.setOnClickListener(v -> {
            String[] holder = {prof.length > 5 ? prof[5] : ""};
            showAvatarPreview(name, null, true, holder, () -> {
                db.saveAvatar(name, holder[0]); toast("头像已更新"); invalidateAllTabs(); showTab(4);
            });
        });
        cardTop.addView(mineAvatar);
        LinearLayout info = col(); info.setPadding(dp(12), 0, dp(8), 0);
        info.addView(nameGenderAge(name, prof));
        LinearLayout idLine = idLine(prof[2]); idLine.setPadding(0, dp(1), 0, 0); info.addView(idLine);
        String myPhone = prof.length > 6 ? prof[6].trim() : "";
        if (!myPhone.isEmpty()) {
            LinearLayout phoneRow = phoneLine(myPhone);
            phoneRow.setPadding(0, dp(3), 0, 0);
            info.addView(phoneRow);
        }
        LinearLayout.LayoutParams infop = lp(0, -2); infop.weight = 1; info.setLayoutParams(infop);
        cardTop.addView(info);
        TextView edit = tv("编辑资料", 13, 0xFF1F7A4D, true);
        edit.setGravity(Gravity.CENTER); edit.setSingleLine(true);
        edit.setBackground(round(LIGHT, 20)); edit.setPadding(dp(9), dp(7), dp(9), dp(7));
        edit.setOnClickListener(v -> showEditProfile());
        cardTop.addView(edit);
        card.addView(cardTop);
        card.addView(bioBubble(prof[3], 10));
        page.addView(card);
        // 宿舍 Beta 白卡
        java.util.List<String[]> members = db.accounts();
        LinearLayout beta = col();
        beta.setBackground(roundStroke(CARD, 0xFFE1E8E1, 20)); beta.setPadding(dp(18), dp(16), dp(18), dp(18));
        LinearLayout.LayoutParams betaP = lp(-1, -2); betaP.setMargins(0, dp(14), 0, 0); beta.setLayoutParams(betaP);
        beta.addView(tv("宿舍 Beta", 18, INK, true));
        TextView cur = tv("当前账号：" + name + (isAdmin() ? "（管理员）" : "") + " · 已有 " + members.size() + "/4 人", 14, SUB, false);
        cur.setPadding(0, dp(8), 0, 0); beta.addView(cur);
        TextView memTitle = tv("成员（" + members.size() + "/4）", 15, INK, true);
        memTitle.setPadding(0, dp(16), 0, dp(4)); beta.addView(memTitle);
        // v100 成员行点一下直接快捷切换（当前账号标「当前」，其他标「切换 ›」，
        // 有未读的账号头像带红色数字角标），不用退出再重新登录
        for (int i = 0; i < members.size(); i++) {
            if (i > 0) {
                View div = new View(this); div.setBackgroundColor(0xFFF0F3F0);
                LinearLayout.LayoutParams divP = lp(-1, Math.max(1, dp(1) / 2));
                divP.setMargins(dp(58), 0, dp(6), 0); div.setLayoutParams(divP); beta.addView(div);
            }
            beta.addView(accountSwitchRow(members.get(i), null));
        }
        if (isAdmin()) {
            LinearLayout inviteRow = row(); inviteRow.setPadding(0, dp(12), 0, 0);
            EditText invite = input("换一个邀请码", false);
            invite.setBackground(round(0xFFEAF3EC, 24)); invite.setPadding(dp(16), dp(12), dp(16), dp(12));
            LinearLayout.LayoutParams invP = lp(0, -2); invP.weight = 1; invP.setMargins(0, 0, dp(10), 0); invite.setLayoutParams(invP);
            inviteRow.addView(invite);
            TextView saveInvite = primaryBtn("保存邀请码");
            saveInvite.setPadding(dp(18), dp(12), dp(18), dp(12));
            saveInvite.setOnClickListener(v -> {
                String code = invite.getText().toString().trim();
                if (code.isEmpty()) { toast("先填新邀请码"); return; }
                db.saveInvite(code); invite.setText(""); toast("邀请码已更新");
            });
            inviteRow.addView(saveInvite);
            beta.addView(inviteRow);
        }
        TextView out = tv("切换账号", 15, 0xFF1F7A4D, true);
        out.setGravity(Gravity.CENTER);
        out.setBackground(round(0xFFEAF3EC, 24)); out.setPadding(0, dp(13), 0, dp(13));
        LinearLayout.LayoutParams outP = lp(-1, -2); outP.setMargins(0, dp(14), 0, 0); out.setLayoutParams(outP);
        out.setOnClickListener(v -> showAccountSwitcher());
        beta.addView(out);
        page.addView(beta);
        // 我的关注 / 我的粉丝 一行浅绿胶囊（只在这里出现一次）
        int[] nums = db.profileStats(name);
        LinearLayout rel = row();
        rel.setBackground(round(0xFFEAF3EC, 24)); rel.setPadding(dp(6), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams relP = lp(-1, -2); relP.setMargins(0, dp(14), 0, 0); rel.setLayoutParams(relP);
        TextView relFollowing = tv("我的关注 " + nums[1], 15, 0xFF5A665E, true);
        relFollowing.setGravity(Gravity.CENTER); relFollowing.setPadding(0, dp(9), 0, dp(9));
        LinearLayout.LayoutParams rfP = lp(0, -2); rfP.weight = 1; relFollowing.setLayoutParams(rfP);
        TextView relFollowers = tv("我的粉丝 " + nums[2], 15, 0xFF5A665E, true);
        relFollowers.setGravity(Gravity.CENTER); relFollowers.setPadding(0, dp(9), 0, dp(9));
        LinearLayout.LayoutParams rfoP = lp(0, -2); rfoP.weight = 1; relFollowers.setLayoutParams(rfoP);
        rel.addView(relFollowing); rel.addView(relFollowers);
        page.addView(rel);
        // 点关注/粉丝直接在当前页展开列表，不进另外一个页面；再点收起
        LinearLayout relBox = col();
        relBox.setBackground(roundStroke(CARD, 0xFFE1E8E1, 16));
        relBox.setPadding(dp(14), dp(6), dp(14), dp(6));
        LinearLayout.LayoutParams relBoxP = lp(-1, -2); relBoxP.setMargins(0, dp(10), 0, 0); relBox.setLayoutParams(relBoxP);
        relBox.setVisibility(View.GONE);
        page.addView(relBox);
        final int[] relOpen = {-1}; // -1 收起，0 关注，1 粉丝
        Runnable[] renderRel = new Runnable[1];
        renderRel[0] = () -> {
            relBox.removeAllViews();
            boolean following = relOpen[0] == 0;
            List<String> names = db.relations(name, following);
            if (names.isEmpty()) {
                TextView e = tv(following ? "还没有关注的人" : "还没有粉丝", 14, SUB, false);
                e.setGravity(Gravity.CENTER); e.setPadding(0, dp(16), 0, dp(16));
                relBox.addView(e);
            }
            for (int i = 0; i < names.size(); i++) {
                String n = names.get(i);
                if (i > 0) {
                    View div = new View(this); div.setBackgroundColor(0xFFF0F2F0);
                    div.setLayoutParams(lp(-1, Math.max(1, dp(1) / 2))); relBox.addView(div);
                }
                LinearLayout line = row(); line.setPadding(0, dp(10), 0, dp(10));
                line.addView(avatar(n, 40));
                TextView relName = tv(displayName(n), 15, INK, true);
                relName.setSingleLine(true); relName.setEllipsize(TextUtils.TruncateAt.END);
                relName.setPadding(dp(12), 0, dp(8), 0);
                LinearLayout.LayoutParams relNameP = lp(0, -2); relNameP.weight = 1; relName.setLayoutParams(relNameP);
                line.addView(relName);
                line.addView(tv("›", 15, SUB, false));
                line.setOnClickListener(v -> showProfile(n));
                relBox.addView(line);
            }
            relFollowing.setBackground(round(relOpen[0] == 0 ? CARD : 0xFFEAF3EC, 20));
            relFollowing.setTextColor(relOpen[0] == 0 ? 0xFF1F7A4D : 0xFF5A665E);
            relFollowers.setBackground(round(relOpen[0] == 1 ? CARD : 0xFFEAF3EC, 20));
            relFollowers.setTextColor(relOpen[0] == 1 ? 0xFF1F7A4D : 0xFF5A665E);
        };
        View.OnClickListener relClick = v -> {
            int which = v == relFollowing ? 0 : 1;
            vibrate();
            if (relOpen[0] == which) {
                relOpen[0] = -1;
                relFollowing.setBackground(round(0xFFEAF3EC, 20)); relFollowing.setTextColor(0xFF5A665E);
                relFollowers.setBackground(round(0xFFEAF3EC, 20)); relFollowers.setTextColor(0xFF5A665E);
                animateExpand(relBox, false);
            } else if (relOpen[0] == -1) {
                relOpen[0] = which; renderRel[0].run();
                animateExpand(relBox, true);
            } else {
                relOpen[0] = which;
                swapExpand(relBox, renderRel[0]);
            }
        };
        relFollowing.setOnClickListener(relClick);
        relFollowers.setOnClickListener(relClick);
        // 账号状态卡
        LinearLayout status = col();
        status.setBackground(roundStroke(CARD, 0xFFE1E8E1, 20)); status.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams statusP = lp(-1, -2); statusP.setMargins(0, dp(14), 0, 0); status.setLayoutParams(statusP);
        String sanction = db.sanctionText(name);
        status.addView(tv(sanction.isEmpty() ? "账号状态：正常" : "账号状态：" + sanction, 17, sanction.isEmpty() ? INK : RED, true));
        TextView statusSub = tv(sanction.isEmpty() ? "可以正常发帖、留言和互动。" : "处理期间不能发帖、评论和私信，到期自动恢复。", 14, SUB, false);
        statusSub.setPadding(0, dp(7), 0, 0); status.addView(statusSub);
        page.addView(status);
        // 申诉中心卡
        LinearLayout appeal = col();
        appeal.setBackground(roundStroke(CARD, 0xFFE1E8E1, 20)); appeal.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams appealP = lp(-1, -2); appealP.setMargins(0, dp(14), 0, 0); appeal.setLayoutParams(appealP);
        appeal.addView(tv("申诉中心", 17, INK, true));
        int appealN = db.myAppealCount(name) + (db.isSanctioned(name) ? 1 : 0);
        TextView appealSub = tv(appealN == 0 ? "无" : appealN + " 条待处理，点这里申诉/修改重提", 14, SUB, false);
        appealSub.setPadding(0, dp(7), 0, 0); appeal.addView(appealSub);
        appeal.setOnClickListener(v -> showAppealCenter());
        page.addView(appeal);
        // v114 开发者模式入口：输特定代码进入，可任意改帖子点赞/收藏/评论数
        LinearLayout devCard = col();
        devCard.setBackground(roundStroke(CARD, 0xFFE1E8E1, 20)); devCard.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams devP = lp(-1, -2); devP.setMargins(0, dp(14), 0, 0); devCard.setLayoutParams(devP);
        devCard.addView(tv("开发者模式", 17, INK, true));
        TextView devSub = tv(devMode() ? "已开启，点这里改帖子数据" : "输入开发者代码进入", 14, SUB, false);
        devSub.setPadding(0, dp(7), 0, 0); devCard.addView(devSub);
        devCard.setOnClickListener(v -> { if (devMode()) showDevPage(); else showDevCodeSheet(); });
        page.addView(devCard);
        // 我的帖子/我的推荐/我的收藏 分段胶囊 + 双列卡
        final int[] ptab = {0};
        LinearLayout tabs = row();
        tabs.setBackground(round(0xFFEAF3EC, 26)); tabs.setPadding(dp(5), dp(5), dp(5), dp(5));
        LinearLayout.LayoutParams tabsP = lp(-1, -2); tabsP.setMargins(0, dp(16), 0, dp(14)); tabs.setLayoutParams(tabsP);
        LinearLayout listBox = col();
        String[] tabNames = {"我的帖子", "我的推荐", "我的收藏"};
        List<TextView> tabViews = new ArrayList<>();
        Runnable renderList = () -> {
            listBox.removeAllViews();
            List<Post> posts = db.profilePosts(name, ptab[0], true);
            if (posts.isEmpty()) {
                TextView e = tv("还没有内容", 14, SUB, false); e.setGravity(Gravity.CENTER); e.setPadding(0, dp(26), 0, dp(26));
                listBox.addView(e);
            } else {
                listBox.addView(postWaterfall(posts));
            }
            for (int i = 0; i < tabViews.size(); i++) {
                boolean sel = ptab[0] == i;
                tabViews.get(i).setBackground(round(sel ? CARD : 0xFFEAF3EC, 22));
                tabViews.get(i).setTextColor(sel ? INK : 0xFF5A665E);
            }
        };
        for (int i = 0; i < tabNames.length; i++) {
            final int idx = i;
            TextView t = tv(tabNames[i], 15, SUB, true); t.setGravity(Gravity.CENTER);
            t.setPadding(dp(6), dp(10), dp(6), dp(10));
            LinearLayout.LayoutParams tp2 = lp(0, -2); tp2.weight = 1; t.setLayoutParams(tp2);
            t.setOnClickListener(v -> { ptab[0] = idx; renderList.run(); });
            tabViews.add(t); tabs.addView(t);
        }
        page.addView(tabs); page.addView(listBox);
        renderList.run();
        return scroll(page);
    }

    // 编辑资料：昵称/头像/简介/电话/性别/生日滚轮（生日只在这里设，主页只显示年龄；电话保存后主页显示）
    void showEditProfile() {
        String name = me();
        String[] prof = db.profile(name);
        LinearLayout page = col(); page.setBackgroundColor(BG);
        page.addView(topBar("编辑资料", null));
        LinearLayout body = col(); body.setPadding(dp(16), dp(14), dp(16), dp(24));
        final String[] avatarPath = {prof.length > 5 ? prof[5] : ""};
        final Runnable[] refreshAvatar = new Runnable[1];
        LinearLayout avatarBox = col(); avatarBox.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout avatarHolder = new FrameLayout(this);
        avatarHolder.setLayoutParams(lp(dp(88), dp(88)));
        avatarBox.addView(avatarHolder);
        TextView avatarHint = tv("点头像换头像", 13, SUB, false); avatarHint.setGravity(Gravity.CENTER);
        avatarHint.setPadding(0, dp(8), 0, dp(6)); avatarBox.addView(avatarHint);
        refreshAvatar[0] = () -> {
            avatarHolder.removeAllViews();
            View av;
            if (avatarPath[0] != null && !avatarPath[0].isEmpty() && new java.io.File(avatarPath[0]).exists()) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Bitmap bm = cachedBitmap(avatarPath[0], dp(176)); if (bm != null) iv.setImageBitmap(bm);
                iv.setOutlineProvider(new ViewOutlineProvider() {
                    public void getOutline(View view, Outline outline) { outline.setOval(0, 0, view.getWidth(), view.getHeight()); }
                });
                iv.setClipToOutline(true);
                av = iv;
            } else av = avatar(name, 88);
            avatarHolder.addView(av, new FrameLayout.LayoutParams(-1, -1));
        };
        refreshAvatar[0].run();
        avatarHolder.setOnClickListener(v ->
            showAvatarPreview(name, avatarPath[0], true, avatarPath, () -> {
                // v101：编辑资料里选完头像立刻保存生效，不用再点保存；
                // 旧版只写进临时变量，没点保存退出去头像就丢了，看着像上传没变化。
                refreshAvatar[0].run();
                db.saveAvatar(name, avatarPath[0]);
                invalidateAllTabs();
                toast("头像已更新");
            }));
        body.addView(avatarBox);
        body.addView(tv("昵称", 14, SUB, true));
        EditText nick = input("昵称", false); nick.setText(name); nick.setSelection(name.length());
        LinearLayout.LayoutParams nickP = lp(-1, -2); nickP.setMargins(0, dp(8), 0, dp(16)); nick.setLayoutParams(nickP);
        body.addView(nick);
        // v102：ID 可以自己改（原来是按昵称自动生成的 6 位数字），别人搜这个 ID 能找到你
        body.addView(tv("ID（别人搜这个ID能找到你）", 14, SUB, true));
        EditText uid = input("设置你的ID", false);
        uid.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        uid.setText(prof[2]); uid.setSelection(uid.getText().length());
        LinearLayout.LayoutParams uidP = lp(-1, -2); uidP.setMargins(0, dp(8), 0, dp(6)); uid.setLayoutParams(uidP);
        body.addView(uid);
        TextView uidHint = tv("4到20位，字母、数字或下划线，不能和别人重复", 12, SUB, false);
        LinearLayout.LayoutParams uidHintP = lp(-1, -2); uidHintP.setMargins(0, 0, 0, dp(16)); uidHint.setLayoutParams(uidHintP);
        body.addView(uidHint);
        body.addView(tv("简介（100字内）", 14, SUB, true));
        EditText bio = input("介绍一下自己", true); bio.setText(prof[3]); bio.setMinLines(3);
        LinearLayout.LayoutParams bioP = lp(-1, -2); bioP.setMargins(0, dp(8), 0, dp(16)); bio.setLayoutParams(bioP);
        body.addView(bio);
        body.addView(tv("电话", 14, SUB, true));
        EditText phone = input("添加电话", false);
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        phone.setText(prof.length > 6 ? prof[6] : "");
        phone.setSelection(phone.getText().length());
        LinearLayout.LayoutParams phoneP = lp(-1, -2); phoneP.setMargins(0, dp(8), 0, dp(16)); phone.setLayoutParams(phoneP);
        body.addView(phone);
        body.addView(tv("性别", 14, SUB, true));
        final String[] gender = {prof[0]};
        LinearLayout genderRow = row(); genderRow.setPadding(0, dp(8), 0, dp(16));
        List<TextView> genderViews = new ArrayList<>();
        for (String gname : new String[]{"男", "女", "保密"}) {
            TextView c = chip(gname, gname.equals(gender[0]) || (gname.equals("保密") && gender[0].isEmpty()));
            LinearLayout.LayoutParams cp = lp(-2, -2); cp.setMargins(0, 0, dp(8), 0); c.setLayoutParams(cp);
            c.setOnClickListener(v -> {
                gender[0] = gname.equals("保密") ? "" : gname;
                for (TextView x : genderViews) {
                    boolean sel = x.getText().equals(gname);
                    x.setBackground(round(sel ? GREEN : LIGHT, 20)); x.setTextColor(sel ? 0xFFFFFFFF : INK);
                }
            });
            genderViews.add(c); genderRow.addView(c);
        }
        body.addView(genderRow);
        body.addView(tv("生日（只显示年龄）", 14, SUB, true));
        final String[] birthday = {prof.length > 4 ? prof[4] : ""};
        TextView birthdayRow = tv(birthday[0].isEmpty() ? "未设置，点这里选" : birthday[0], 15, INK, false);
        birthdayRow.setBackground(round(0xFFF0F3F0, 14)); birthdayRow.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams brP = lp(-1, -2); brP.setMargins(0, dp(8), 0, dp(22)); birthdayRow.setLayoutParams(brP);
        birthdayRow.setOnClickListener(v -> showBirthdayPicker(birthday[0], picked -> {
            birthday[0] = picked;
            birthdayRow.setText(picked.isEmpty() ? "未设置，点这里选" : picked);
        }));
        body.addView(birthdayRow);
        TextView save = primaryBtn("保存");
        save.setOnClickListener(v -> {
            String newNick = nick.getText().toString().trim();
            String newBio = bio.getText().toString().trim();
            if (newNick.isEmpty()) { toast("昵称不能为空"); return; }
            if (newBio.length() > 100) { toast("简介最多100字"); return; }
            String err = db.updateProfile(name, newNick, gender[0], newBio, birthday[0], avatarPath[0], phone.getText().toString().trim(), uid.getText().toString().trim());
            if (err != null) { toast(err); return; }
            prefs.edit().putString("nickname", newNick).apply();
            toast("已保存");
            invalidateAllTabs(); popOverlay(); showTab(4);
        });
        body.addView(save);
        ScrollView sv = scroll(body);
        sv.setLayoutParams(lp(-1, 0)); ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        page.addView(sv);
        pushOverlay(page);
    }

    interface BirthdayCallback { void onPick(String birthday); }

    // 生日年月日滚轮（网页版式）：底部弹层滑入、遮罩淡入，滚轮咔嚓触感，
    // 中间浅绿胶囊高亮+上下细线，左上清除，底部取消/确定；年份1900到今年，未来日期不能选
    void stylePicker(NumberPicker picker) {
        picker.setDescendantFocusability(NumberPicker.FOCUS_BLOCK_DESCENDANTS);
        picker.setFadingEdgeLength(dp(46));
        try {
            java.lang.reflect.Field divider = NumberPicker.class.getDeclaredField("mSelectionDivider");
            divider.setAccessible(true);
            divider.set(picker, new android.graphics.drawable.ColorDrawable(0x00000000));
        } catch (Exception ignored) {}
        try {
            java.lang.reflect.Field paintField = NumberPicker.class.getDeclaredField("mSelectorWheelPaint");
            paintField.setAccessible(true);
            Paint paint = (Paint) paintField.get(picker);
            paint.setColor(INK);
            paint.setTextSize(dp(19));
        } catch (Exception ignored) {}
        for (int i = 0; i < picker.getChildCount(); i++) {
            View child = picker.getChildAt(i);
            if (child instanceof EditText) {
                EditText et = (EditText) child;
                et.setTextColor(INK); et.setTextSize(19);
                et.setTypeface(Typeface.DEFAULT_BOLD);
            }
        }
    }

    void showBirthdayPicker(String current, BirthdayCallback cb) {
        java.util.Calendar now = java.util.Calendar.getInstance();
        int curYear = now.get(java.util.Calendar.YEAR);
        int curMonth = now.get(java.util.Calendar.MONTH) + 1;
        int curDay = now.get(java.util.Calendar.DAY_OF_MONTH);
        int[] ymd = {curYear - 20, 1, 1};
        if (current != null && current.matches("\\d{4}-\\d{1,2}-\\d{1,2}")) {
            String[] parts = current.split("-");
            ymd[0] = Integer.parseInt(parts[0]); ymd[1] = Integer.parseInt(parts[1]); ymd[2] = Integer.parseInt(parts[2]);
        }
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x59000000);
        LinearLayout sheet = col();
        sheet.setBackground(softCard(24)); softElev(sheet, 10); sheet.setPadding(dp(18), dp(14), dp(18), dp(18));
        LinearLayout head = row();
        final Runnable[] closer = new Runnable[1];
        TextView clear = tv("清除", 15, SUB, false);
        clear.setPadding(dp(4), dp(4), dp(12), dp(4));
        clear.setOnClickListener(v -> { closer[0].run(); new android.os.Handler().postDelayed(() -> cb.onPick(""), 240); });
        head.addView(clear);
        TextView title = tv("选择生日", 16, INK, true); title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleP = lp(0, -2); titleP.weight = 1; title.setLayoutParams(titleP);
        head.addView(title);
        View spacer = new View(this); spacer.setLayoutParams(lp(dp(44), 1)); head.addView(spacer);
        sheet.addView(head);
        FrameLayout wheelBox = new FrameLayout(this);
        View highlight = new View(this);
        highlight.setBackground(round(LIGHT, 18));
        FrameLayout.LayoutParams hlP = new FrameLayout.LayoutParams(-1, dp(46), Gravity.CENTER);
        wheelBox.addView(highlight, hlP);
        // 高亮胶囊上下细线（网页版/记账滚轮式）
        for (int side = -1; side <= 1; side += 2) {
            View line = new View(this); line.setBackgroundColor(0xFF9DB8A6);
            FrameLayout.LayoutParams lineP = new FrameLayout.LayoutParams(-1, Math.max(1, dp(1) / 2), Gravity.CENTER);
            lineP.setMargins(0, side < 0 ? 0 : dp(46), 0, side < 0 ? dp(46) : 0);
            wheelBox.addView(line, lineP);
        }
        LinearLayout wheels = row(); wheels.setGravity(Gravity.CENTER);
        NumberPicker yearPicker = new NumberPicker(this);
        yearPicker.setMinValue(1900); yearPicker.setMaxValue(curYear); yearPicker.setValue(Math.max(1900, Math.min(curYear, ymd[0])));
        yearPicker.setWrapSelectorWheel(false);
        NumberPicker monthPicker = new NumberPicker(this);
        monthPicker.setMinValue(1); monthPicker.setMaxValue(12); monthPicker.setValue(ymd[1]);
        NumberPicker dayPicker = new NumberPicker(this);
        dayPicker.setMinValue(1); dayPicker.setMaxValue(31); dayPicker.setValue(ymd[2]);
        for (NumberPicker picker : new NumberPicker[]{yearPicker, monthPicker, dayPicker}) {
            stylePicker(picker);
            LinearLayout.LayoutParams pp = lp(0, dp(190)); pp.weight = 1; picker.setLayoutParams(pp);
            wheels.addView(picker);
        }
        wheelBox.addView(wheels, new FrameLayout.LayoutParams(-1, -2));
        sheet.addView(wheelBox);
        Runnable clampDay = () -> {
            int y = yearPicker.getValue(), m = monthPicker.getValue();
            java.util.Calendar cal = java.util.Calendar.getInstance();
            cal.set(y, m - 1, 1);
            int maxDay = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH);
            if (y == curYear && m == curMonth) maxDay = Math.min(maxDay, curDay);
            dayPicker.setMaxValue(maxDay);
            if (dayPicker.getValue() > maxDay) dayPicker.setValue(maxDay);
        };
        // 滚轮咔嚓感：每滚一格轻震+点击声
        NumberPicker.OnValueChangeListener tick = (picker, o, n) -> {
            try { android.os.Vibrator vib = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE); if (vib != null) vib.vibrate(6); } catch (Exception ignored) {}
            picker.playSoundEffect(SoundEffectConstants.CLICK);
        };
        yearPicker.setOnValueChangedListener((p, o, n) -> {
            tick.onValueChange(p, o, n);
            if (n == curYear && monthPicker.getValue() > curMonth) monthPicker.setValue(curMonth);
            monthPicker.setMaxValue(n == curYear ? curMonth : 12);
            clampDay.run();
        });
        monthPicker.setOnValueChangedListener((p, o, n) -> { tick.onValueChange(p, o, n); clampDay.run(); });
        dayPicker.setOnValueChangedListener(tick);
        if (yearPicker.getValue() == curYear) monthPicker.setMaxValue(curMonth);
        clampDay.run();
        LinearLayout ops = row(); ops.setPadding(0, dp(14), 0, 0);
        TextView cancel = chip("取消", false);
        cancel.setPadding(dp(24), dp(11), dp(24), dp(11));
        LinearLayout.LayoutParams cancelP = lp(0, -2); cancelP.weight = 1; cancelP.setMargins(0, 0, dp(10), 0); cancel.setLayoutParams(cancelP);
        cancel.setOnClickListener(v -> closer[0].run());
        TextView ok = primaryBtn("确定");
        LinearLayout.LayoutParams okP = lp(0, -2); okP.weight = 1; ok.setLayoutParams(okP);
        ok.setOnClickListener(v -> {
            String picked = String.format(Locale.CHINA, "%04d-%02d-%02d", yearPicker.getValue(), monthPicker.getValue(), dayPicker.getValue());
            closer[0].run();
            new android.os.Handler().postDelayed(() -> cb.onPick(picked), 240);
        });
        ops.addView(cancel); ops.addView(ok);
        sheet.addView(ops);
        FrameLayout.LayoutParams sheetP = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        sheetP.setMargins(dp(10), 0, dp(10), dp(12));
        dim.addView(sheet, sheetP);
        closer[0] = sheetCloser(dim, sheet);
        activeSheetClose = closer[0];
        dim.setOnClickListener(v -> closer[0].run());
        sheet.setOnClickListener(v -> {});
        pushOverlay(dim);
        sheetIn(dim, sheet);
        // 三列滚轮依次淡入上移
        NumberPicker[] all = {yearPicker, monthPicker, dayPicker};
        for (int i = 0; i < all.length; i++) {
            all[i].setAlpha(0f); all[i].setTranslationY(dp(14));
            all[i].animate().alpha(1f).translationY(0).setStartDelay(90 + i * 60).setDuration(280)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        }
    }

    void showPostList(String title, String type) {
        LinearLayout page = col(); page.setBackgroundColor(BG);
        page.addView(topBar(title, null));
        LinearLayout body = col(); body.setPadding(dp(16), dp(12), dp(16), dp(16));
        List<Post> posts = db.myPosts(me(), type);
        if (posts.isEmpty()) body.addView(tv("还没有内容", 15, SUB, false));
        else body.addView(postWaterfall(posts));
        page.addView(scroll(body)); pushOverlay(page);
    }

    // 审核台四区（网页版式）：待审核 / 申诉处理 / 举报处理 / 用户管理
    void showAdmin() {
        invalidateTabs(0, 1, 4); // 审核结果回来刷新帖子/我的页，位置恢复
        LinearLayout page = col(); page.setBackgroundColor(BG);
        page.addView(topBar("审核台", null));
        LinearLayout body = col(); body.setPadding(dp(16), dp(6), dp(16), dp(28));
        ScrollView sv = scroll(body);
        sv.setLayoutParams(lp(-1, 0)); ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        page.addView(sv);
        pushOverlay(page);
        renderAdmin(body);
    }

    LinearLayout adminBox() {
        LinearLayout box = col();
        box.setBackground(roundStroke(CARD, 0xFFE1E8E1, 18));
        box.setPadding(dp(16), dp(6), dp(16), dp(6));
        LinearLayout.LayoutParams p = lp(-1, -2); p.setMargins(0, dp(10), 0, dp(20)); box.setLayoutParams(p);
        return box;
    }
    void addAdminSection(LinearLayout body, String title, int count, LinearLayout box, String emptyText) {
        LinearLayout head = row(); head.setPadding(dp(2), dp(10), 0, 0);
        head.addView(tv(title, 18, INK, true));
        if (count > 0) {
            TextView badge = unreadBadge(count);
            LinearLayout.LayoutParams bp = lp(-2, dp(18)); bp.setMargins(dp(8), 0, 0, 0); badge.setLayoutParams(bp);
            head.addView(badge);
        }
        body.addView(head);
        if (count == 0) {
            TextView e = tv(emptyText, 15, SUB, false);
            e.setPadding(0, dp(12), 0, dp(12));
            box.addView(e);
        }
        body.addView(box);
    }
    void adminDivider(LinearLayout box) {
        View div = new View(this); div.setBackgroundColor(0xFFF0F2F0);
        div.setLayoutParams(lp(-1, Math.max(1, dp(1) / 2))); box.addView(div);
    }
    LinearLayout adminRow(String title, String sub, Runnable onClick) {
        // 卡片撑满整行宽：标题/理由右侧空白、按钮行右侧空白点下去也算点卡片（按钮自己消费点击，不受影响）
        LinearLayout card = col(); card.setPadding(0, dp(12), 0, dp(12));
        card.setLayoutParams(lp(-1, -2));
        card.addView(tv(title, 16, INK, true));
        if (sub != null && !sub.isEmpty()) {
            TextView st = tv(sub, 13, SUB, false); st.setPadding(0, dp(4), 0, 0); card.addView(st);
        }
        if (onClick != null) card.setOnClickListener(v -> onClick.run());
        return card;
    }
    LinearLayout adminOps() {
        LinearLayout ops = row(); ops.setPadding(0, dp(10), 0, 0);
        return ops;
    }
    TextView adminBtn(String label, boolean primary, Runnable act) {
        TextView b = chip(label, primary);
        b.setTextSize(13); b.setPadding(dp(14), dp(7), dp(14), dp(7));
        LinearLayout.LayoutParams bp = lp(-2, -2); bp.setMargins(0, 0, dp(8), 0); b.setLayoutParams(bp);
        b.setOnClickListener(v -> act.run());
        return b;
    }
    void showDurationSheet(String who, String typeLabel, java.util.function.IntConsumer pick) {
        String[] labels = {"1天", "3天", "7天", "15天", "30天", "永久"};
        int[] days = {1, 3, 7, 15, 30, -1};
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int d = days[i];
            acts[i] = () -> pick.accept(d);
        }
        showWeChatSheet(typeLabel + " " + who, "选择时长，到期自动恢复，也可以提前解除。",
            labels, new boolean[]{false, false, false, false, false, true}, acts);
    }
    String remainingText(long until) {
        if (until < 0) return "永久";
        long left = until - System.currentTimeMillis();
        if (left <= 0) return "已到期";
        long hours = left / 3600000L;
        if (hours >= 24) return "剩余 " + (hours / 24) + " 天 " + (hours % 24) + " 小时";
        if (hours >= 1) return "剩余 " + hours + " 小时";
        return "剩余不到 1 小时";
    }

    void renderAdmin(final LinearLayout body) {
        body.removeAllViews();
        // 待审核
        List<Post> pending = db.pendingPosts();
        LinearLayout pendingBox = adminBox();
        for (int i = 0; i < pending.size(); i++) {
            Post post = pending.get(i);
            if (i > 0) adminDivider(pendingBox);
            LinearLayout card = adminRow(post.title, "", () -> showDetail(post.id));
            LinearLayout ops = adminOps();
            ops.addView(adminBtn("通过审核", true, () -> { db.approve(post.id); toast("审核通过"); renderAdmin(body); updateAuditFab(); }));
            ops.addView(adminBtn("打回修改", false, () -> { db.returnPost(post.id); toast("已打回修改"); renderAdmin(body); updateAuditFab(); }));
            card.addView(ops); pendingBox.addView(card);
        }
        addAdminSection(body, "待审核", pending.size(), pendingBox, "暂无待审核帖子");
        // 申诉处理：真实申诉帖 + 示例申诉
        List<Post> appeals = db.appealPosts();
        List<AdminItem> appealItems = db.adminItems("appeal");
        LinearLayout appealBox = adminBox();
        int appealIdx = 0;
        for (Post post : appeals) {
            if (appealIdx++ > 0) adminDivider(appealBox);
            // 点申诉卡任意位置（标题/理由/空白处）进帖子详情，看完再判断通过申诉还是维持打回；
            // 两个按钮自己消费点击，点按钮不会误进详情
            LinearLayout card = adminRow(post.title, post.appealReason.isEmpty() ? "" : "申诉理由：" + post.appealReason,
                () -> showDetail(post.id));
            pressBg(card);
            LinearLayout ops = adminOps();
            ops.addView(adminBtn("通过申诉", true, () -> { db.approve(post.id); toast("申诉通过，帖子已展示"); renderAdmin(body); updateAuditFab(); }));
            ops.addView(adminBtn("维持打回", false, () -> { db.keepReturned(post.id); toast("已维持打回"); renderAdmin(body); updateAuditFab(); }));
            card.addView(ops); appealBox.addView(card);
        }
        for (AdminItem item : appealItems) {
            if (appealIdx++ > 0) adminDivider(appealBox);
            // 示例申诉同样点卡任意位置进对应帖子详情（如「示例申诉：出闲置台灯被打回」→「出闲置台灯」帖）；
            // 账号申诉点卡进申诉人主页看资料再判断；找不到对应帖子时才退回说明弹层，不让点击没反应
            boolean sanctionAppeal = item.title != null && item.title.startsWith("账号申诉：");
            LinearLayout card = adminRow(item.title, item.detail, () -> {
                if (sanctionAppeal && item.author != null && !item.author.isEmpty()) { showProfile(item.author); return; }
                String t = item.title == null ? "" : item.title.trim();
                if (t.startsWith("示例申诉：")) t = t.substring("示例申诉：".length());
                if (t.endsWith("被打回")) t = t.substring(0, t.length() - "被打回".length());
                Post target = db.postByTitleAuthor(t.trim(), item.author);
                if (target != null) showDetail(target.id);
                else showWeChatSheet(item.title, item.detail, new String[]{"知道了"}, new boolean[]{false}, new Runnable[]{null});
            });
            pressBg(card);
            LinearLayout ops = adminOps();
            ops.addView(adminBtn("通过申诉", true, () -> {
                if (sanctionAppeal) db.clearSanction(item.author);
                db.closeAdminItem(item.id);
                toast(sanctionAppeal ? "申诉通过，账号已恢复" : "申诉通过");
                renderAdmin(body); updateAuditFab();
            }));
            ops.addView(adminBtn(sanctionAppeal ? "维持处罚" : "维持打回", false, () -> {
                db.closeAdminItem(item.id);
                toast(sanctionAppeal ? "已维持处罚" : "已维持打回");
                renderAdmin(body); updateAuditFab();
            }));
            card.addView(ops); appealBox.addView(card);
        }
        addAdminSection(body, "申诉处理", appeals.size() + appealItems.size(), appealBox, "暂无申诉处理");
        // 举报处理：真实被举报帖 + 示例/用户举报。处理完（忽略/下架/禁言/封号）一律关闭这条，
        // 重新渲染后不再显示（帖子 moderation 清掉、admin_items status=closed），角标同步减少
        List<Post> reports = db.reportPosts();
        List<AdminItem> reportItems = db.adminItems("report");
        LinearLayout reportBox = adminBox();
        int reportIdx = 0;
        for (Post post : reports) {
            if (reportIdx++ > 0) adminDivider(reportBox);
            LinearLayout card = adminRow(post.title, post.reportReason.isEmpty() ? "" : "举报理由：" + post.reportReason,
                () -> showDetail(post.id));
            LinearLayout ops = adminOps();
            ops.addView(adminBtn("忽略举报", true, () -> { db.ignoreReportPost(post.id); toast("已忽略举报，帖子照常展示"); renderAdmin(body); updateAuditFab(); }));
            ops.addView(adminBtn("下架帖子", false, () ->
                showWeChatSheet(null, "下架后这篇帖子不再展示，确定吗？",
                    new String[]{"下架帖子"}, new boolean[]{true},
                    new Runnable[]{() -> { db.removeReportedPost(post.id); toast("帖子已下架"); renderAdmin(body); updateAuditFab(); }})));
            card.addView(ops);
            // 被举报帖子也能直接处理作者：禁言/封号后这条举报一并关闭
            LinearLayout ops2 = adminOps();
            ops2.addView(adminBtn("禁言作者", false, () -> showDurationSheet(post.author, "禁言", days -> {
                db.sanction(post.author, "mute", days); db.ignoreReportPost(post.id);
                toast("已禁言 " + post.author); renderAdmin(body); updateAuditFab();
            })));
            ops2.addView(adminBtn("封号作者", false, () -> showDurationSheet(post.author, "封号", days -> {
                db.sanction(post.author, "ban", days); db.ignoreReportPost(post.id);
                toast("已封号 " + post.author); renderAdmin(body); updateAuditFab();
            })));
            card.addView(ops2); reportBox.addView(card);
        }
        for (AdminItem item : reportItems) {
            if (reportIdx++ > 0) adminDivider(reportBox);
            // 卡片标题统一「被举报用户：X」；点卡片任意位置看详细理由和举报人
            String reported = item.author == null || item.author.isEmpty()
                ? item.title.replace("举报用户：", "").replace("被举报用户：", "") : item.author;
            String detail = item.detail == null ? "" : item.detail;
            String reason = detail, reporter = "";
            int paren = detail.lastIndexOf("（");
            if (paren >= 0 && detail.endsWith("举报）")) {
                reporter = detail.substring(paren + 1, detail.length() - 3).trim();
                reason = detail.substring(0, paren).trim();
            }
            if (reason.startsWith("举报理由：")) reason = reason.substring("举报理由：".length());
            final String fReason = reason, fReporter = reporter;
            LinearLayout card = adminRow("被举报用户：" + reported,
                "举报理由：" + fReason + (fReporter.isEmpty() ? "" : "（" + fReporter + " 举报）"),
                () -> showWeChatSheet("被举报用户：" + reported,
                    "被举报用户：" + reported + "\n举报理由：" + fReason
                        + "\n举报人：" + (fReporter.isEmpty() ? "未记录" : fReporter),
                    new String[]{"知道了"}, new boolean[]{false}, new Runnable[]{null}));
            pressBg(card);
            LinearLayout ops = adminOps();
            ops.addView(adminBtn("忽略举报", true, () -> { db.closeAdminItem(item.id); toast("已忽略举报"); renderAdmin(body); updateAuditFab(); }));
            // 举报处理不能只有忽略：可直接禁言/封号被举报用户，处理完这条举报关闭
            final String reportedName = reported;
            ops.addView(adminBtn("禁言", false, () -> showDurationSheet(reportedName, "禁言", days -> {
                db.sanction(reportedName, "mute", days); db.closeAdminItem(item.id);
                toast("已禁言 " + reportedName); renderAdmin(body); updateAuditFab();
            })));
            ops.addView(adminBtn("封号", false, () -> showDurationSheet(reportedName, "封号", days -> {
                db.sanction(reportedName, "ban", days); db.closeAdminItem(item.id);
                toast("已封号 " + reportedName); renderAdmin(body); updateAuditFab();
            })));
            card.addView(ops); reportBox.addView(card);
        }
        addAdminSection(body, "举报处理", reports.size() + reportItems.size(), reportBox, "暂无举报处理");
        // 用户管理：只收被举报满 10 次的用户
        List<String[]> users = db.reportedUsers();
        LinearLayout userBox = adminBox();
        for (int i = 0; i < users.size(); i++) {
            String[] u = users.get(i); // nick, count, reasons, sanctionType, sanctionUntil
            if (i > 0) adminDivider(userBox);
            String nick = u[0];
            long until = 0;
            try { until = Long.parseLong(u[4]); } catch (Exception ignored) {}
            boolean sanctioned = !u[3].isEmpty() && (until < 0 || until > System.currentTimeMillis());
            String sub = "被举报 " + u[1] + " 次" + (u[2].isEmpty() ? "" : " · " + u[2]);
            LinearLayout card = adminRow(nick, sub, () -> showProfile(nick));
            LinearLayout ops = adminOps();
            if (sanctioned) {
                TextView state = tv((u[3].equals("ban") ? "已封号" : "已禁言") + " · " + remainingText(until), 13, RED, true);
                LinearLayout.LayoutParams stateP = lp(0, -2); stateP.weight = 1; state.setLayoutParams(stateP);
                ops.addView(state);
                ops.addView(adminBtn(u[3].equals("ban") ? "恢复账号" : "解除禁言", true,
                    () -> { db.clearSanction(nick); toast("已恢复"); renderAdmin(body); }));
            } else {
                ops.addView(adminBtn("禁言", false, () -> showDurationSheet(nick, "禁言", days -> {
                    db.sanction(nick, "mute", days); toast("已禁言"); renderAdmin(body);
                })));
                ops.addView(adminBtn("封号", false, () -> showDurationSheet(nick, "封号", days -> {
                    db.sanction(nick, "ban", days); toast("已封号"); renderAdmin(body);
                })));
            }
            card.addView(ops); userBox.addView(card);
        }
        addAdminSection(body, "用户管理", users.size(), userBox, "暂无用户管理");
    }

    // 申诉中心：被打回/申诉中的帖子，申诉、修改重提、删除
    void showAppealCenter() {
        // 不预先标记刷新：没操作直接返回时我的页原样保留在原位置
        LinearLayout page = col(); page.setBackgroundColor(BG);
        page.addView(topBar("申诉中心", null));
        LinearLayout body = col(); body.setPadding(dp(16), dp(10), dp(16), dp(28));
        ScrollView sv = scroll(body);
        sv.setLayoutParams(lp(-1, 0)); ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        page.addView(sv);
        pushOverlay(page);
        renderAppealCenter(body);
    }
    void renderAppealCenter(final LinearLayout body) {
        body.removeAllViews();
        // 账号被禁言/封号：这里申诉，申诉进审核台「申诉处理」，管理员通过后账号恢复
        String sanction = db.sanctionText(me());
        if (!sanction.isEmpty()) {
            boolean appealing = db.hasOpenSanctionAppeal(me());
            LinearLayout card = col();
            card.setBackground(roundStroke(CARD, 0xFFE1E8E1, 18)); card.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams cp = lp(-1, -2); cp.setMargins(0, 0, 0, dp(12)); card.setLayoutParams(cp);
            card.addView(tv("账号申诉", 16, INK, true));
            TextView state = tv(appealing ? sanction + "，申诉中，等管理员处理" : sanction + "，可以申诉", 13, RED, false);
            state.setPadding(0, dp(4), 0, 0); card.addView(state);
            if (!appealing) {
                LinearLayout ops = adminOps();
                ops.addView(adminBtn("申诉", true, () -> {
                    String[] reasons = {"没有违规", "已被举报误伤", "其他"};
                    Runnable[] acts = new Runnable[reasons.length];
                    for (int i = 0; i < reasons.length; i++) {
                        final String reason = reasons[i];
                        acts[i] = () -> { db.submitSanctionAppeal(me(), reason); invalidateTabs(4); toast("申诉已提交"); renderAppealCenter(body); updateAuditFab(); };
                    }
                    showWeChatSheet("申诉理由", "选择理由提交给管理员，到申诉处理里审核。", reasons,
                        new boolean[]{false, false, false}, acts);
                }));
                card.addView(ops);
            }
            body.addView(card);
        }
        List<Post> posts = db.myAppealPosts(me());
        if (posts.isEmpty() && sanction.isEmpty()) {
            TextView e = tv("无", 15, SUB, false);
            e.setBackground(roundStroke(CARD, 0xFFE1E8E1, 18)); e.setPadding(dp(16), dp(16), dp(16), dp(16));
            body.addView(e);
            return;
        }
        for (Post post : posts) {
            boolean appealing = "appeal".equals(post.moderation);
            LinearLayout card = col();
            card.setBackground(roundStroke(CARD, 0xFFE1E8E1, 18)); card.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams cp = lp(-1, -2); cp.setMargins(0, 0, 0, dp(12)); card.setLayoutParams(cp);
            card.addView(tv(post.title, 16, INK, true));
            TextView state = tv(appealing ? "申诉中，等管理员处理" : "已被打回修改", 13, RED, false);
            state.setPadding(0, dp(4), 0, 0); card.addView(state);
            card.setOnClickListener(v -> showDetail(post.id));
            LinearLayout ops = adminOps();
            if (!appealing) {
                ops.addView(adminBtn("申诉", true, () -> {
                    String[] reasons = {"内容没有违规", "已按要求修改", "其他"};
                    Runnable[] acts = new Runnable[reasons.length];
                    for (int i = 0; i < reasons.length; i++) {
                        final String reason = reasons[i];
                        acts[i] = () -> { db.submitAppeal(post.id, reason); invalidateTabs(0, 1, 4); toast("申诉已提交"); renderAppealCenter(body); updateAuditFab(); };
                    }
                    showWeChatSheet("申诉理由", "选择理由提交给管理员。", reasons,
                        new boolean[]{false, false, false}, acts);
                }));
                ops.addView(adminBtn("修改重提", false, () -> { db.resubmitPost(post.id); invalidateTabs(0, 1, 4); toast("已重新提交审核"); renderAppealCenter(body); updateAuditFab(); }));
            }
            ops.addView(adminBtn("删除", false, () ->
                showWeChatSheet(null, "删掉这篇帖子吗？删掉后不能恢复。",
                    new String[]{"删除帖子"}, new boolean[]{true},
                    new Runnable[]{() -> { db.deletePost(post.id); invalidateTabs(0, 1, 4); toast("已删除"); renderAppealCenter(body); updateAuditFab(); }})));
            card.addView(ops);
            body.addView(card);
        }
    }

    static class IconView extends View {
        String type; final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean filled = false;
        float voicePhase = -1f; // 评论语音播放中声波连续相位：-1 静止，>=0 三道弧平滑明暗流动
        int voiceStep = -1; // 私信微信语音播放步：-1 静止三道全显，0/1/2 逐道出现（微信式）
        IconView(Context c, String type, int color) {
            super(c); this.type = type;
            paint.setColor(color); paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
        }
        void setType(String t) { type = t; invalidate(); }
        void setState(int color, boolean filled) {
            this.filled = filled; paint.setColor(color);
            paint.setStyle(filled ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
            invalidate();
        }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), u = Math.min(w, h) / 24f;
            paint.setStrokeWidth(1.8f * u);
            if (type.equals("image") || type.equals("at") || type.equals("emoji")
                    || type.equals("mic") || type.equals("keyboard") || type.equals("pin")) paint.setStrokeWidth(2.05f * u);
            if (type.equals("sadface")) {
                // 小红书踩：圆脸+两眼+下弯嘴；选中时浅填色
                if (filled) {
                    int col = paint.getColor();
                    paint.setStyle(Paint.Style.FILL); paint.setAlpha(36);
                    cv.drawCircle(12*u, 12*u, 8.6f*u, paint);
                    paint.setAlpha(255); paint.setColor(col); paint.setStyle(Paint.Style.STROKE);
                }
                cv.drawCircle(12*u, 12*u, 8.6f*u, paint);
                paint.setStyle(Paint.Style.FILL);
                cv.drawCircle(8.8f*u, 10.2f*u, 1.05f*u, paint);
                cv.drawCircle(15.2f*u, 10.2f*u, 1.05f*u, paint);
                paint.setStyle(Paint.Style.STROKE);
                Path mouth = new Path();
                mouth.moveTo(8.4f*u, 16.4f*u); mouth.quadTo(12*u, 13.8f*u, 15.6f*u, 16.4f*u);
                cv.drawPath(mouth, paint);
                return;
            }
            if (type.equals("chatbubble")) {
                // 小红书评论气泡：圆角气泡+小尾巴+两点
                Path b = new Path();
                b.addOval(new RectF(2.6f*u, 3.2f*u, 21.4f*u, 19.6f*u), Path.Direction.CW);
                b.moveTo(6.4f*u, 17.8f*u); b.lineTo(5.2f*u, 21.6f*u); b.lineTo(10.2f*u, 19.2f*u);
                cv.drawPath(b, paint);
                paint.setStyle(Paint.Style.FILL);
                cv.drawCircle(8.6f*u, 11.4f*u, 1.25f*u, paint);
                cv.drawCircle(15.4f*u, 11.4f*u, 1.25f*u, paint);
                paint.setStyle(Paint.Style.STROKE);
                return;
            }
            Path p = new Path();
            switch (type) {
                case "home":
                    p.moveTo(4*u,11*u); p.lineTo(12*u,4*u); p.lineTo(20*u,11*u);
                    p.moveTo(6*u,9.5f*u); p.lineTo(6*u,20*u); p.lineTo(18*u,20*u); p.lineTo(18*u,9.5f*u);
                    break;
                case "chat":
                    p.moveTo(5*u,5*u); p.lineTo(19*u,5*u); p.quadTo(21*u,5*u,21*u,7*u); p.lineTo(21*u,15*u);
                    p.quadTo(21*u,17*u,19*u,17*u); p.lineTo(10*u,17*u); p.lineTo(5*u,21*u); p.lineTo(5*u,7*u);
                    p.quadTo(5*u,5*u,5*u,5*u);
                    break;
                case "bell":
                    p.moveTo(6*u,16*u); p.lineTo(6*u,11*u); p.cubicTo(6*u,7*u,8.5f*u,5*u,12*u,5*u);
                    p.cubicTo(15.5f*u,5*u,18*u,7*u,18*u,11*u); p.lineTo(18*u,16*u); p.lineTo(20*u,19*u); p.lineTo(4*u,19*u); p.close();
                    p.moveTo(10*u,21.5f*u); p.quadTo(12*u,22.8f*u,14*u,21.5f*u);
                    break;
                case "person":
                    cv.drawCircle(12*u, 8*u, 3.6f*u, paint);
                    p.moveTo(5*u,20.5f*u); p.cubicTo(5.5f*u,16.5f*u,8.5f*u,14.5f*u,12*u,14.5f*u);
                    p.cubicTo(15.5f*u,14.5f*u,18.5f*u,16.5f*u,19*u,20.5f*u);
                    break;
                case "tag":
                    p.moveTo(5*u,4*u); p.lineTo(12*u,4*u); p.lineTo(20*u,12*u); p.lineTo(12*u,20*u); p.lineTo(4*u,12*u); p.lineTo(4*u,5*u); p.close();
                    cv.drawCircle(8.2f*u, 8.2f*u, 1.3f*u, paint);
                    break;
                case "search":
                    cv.drawCircle(10.5f*u, 10.5f*u, 6.5f*u, paint);
                    p.moveTo(15.5f*u,15.5f*u); p.lineTo(20.5f*u,20.5f*u);
                    break;
                case "mega":
                    p.moveTo(4*u,10.5f*u); p.lineTo(16.5f*u,5.5f*u); p.lineTo(16.5f*u,18.5f*u); p.lineTo(4*u,13.5f*u); p.close();
                    p.moveTo(7*u,13.8f*u); p.lineTo(8.2f*u,20*u); p.lineTo(11.2f*u,20*u); p.lineTo(10.6f*u,14.6f*u);
                    p.moveTo(19.3f*u,9.3f*u); p.quadTo(21.3f*u,12*u,19.3f*u,14.7f*u);
                    break;
                case "star":
                    for (int i = 0; i < 10; i++) {
                        double ang = Math.PI / 2 + i * Math.PI / 5;
                        float rad = (i % 2 == 0 ? 8.6f : 3.9f) * u;
                        float x = 12*u + (float)(Math.cos(ang) * rad), y = 12*u - (float)(Math.sin(ang) * rad);
                        if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
                    }
                    p.close();
                    break;
                case "back":
                    p.moveTo(15*u,4.5f*u); p.lineTo(8*u,12*u); p.lineTo(15*u,19.5f*u);
                    break;
                case "share":
                    // v112 小红书右上转发图标（测试截图）：空心向右弯箭头，左下弯尾、
                    // 箭头竖直底边、尖端朝右，内侧下弯回尾部；不是右上斜线箭头。
                    paint.setStrokeWidth(1.4f * u);
                    p.moveTo(3.8f*u, 18.8f*u);
                    p.cubicTo(4.0f*u, 13.7f*u, 7.2f*u, 10.7f*u, 11.8f*u, 9.7f*u);
                    p.lineTo(11.8f*u, 6.2f*u);
                    p.lineTo(20.8f*u, 12.0f*u);
                    p.lineTo(11.8f*u, 17.8f*u);
                    p.lineTo(11.8f*u, 14.0f*u);
                    p.cubicTo(8.8f*u, 14.2f*u, 6.5f*u, 15.7f*u, 6.1f*u, 18.1f*u);
                    p.quadTo(4.7f*u, 19.3f*u, 3.8f*u, 18.8f*u);
                    p.close();
                    break;
                case "sort":
                    p.moveTo(4*u,6*u); p.lineTo(20*u,6*u);
                    p.moveTo(7*u,12*u); p.lineTo(17*u,12*u);
                    p.moveTo(10*u,18*u); p.lineTo(14*u,18*u);
                    break;
                case "image":
                    p.moveTo(4*u,6*u); p.lineTo(20*u,6*u); p.quadTo(21*u,6*u,21*u,7.5f*u);
                    p.lineTo(21*u,17*u); p.quadTo(21*u,18.5f*u,20*u,18.5f*u); p.lineTo(4*u,18.5f*u);
                    p.quadTo(3*u,18.5f*u,3*u,17*u); p.lineTo(3*u,7.5f*u); p.quadTo(3*u,6*u,4*u,6*u);
                    cv.drawCircle(8.5f*u, 10*u, 1.6f*u, paint);
                    p.moveTo(4*u,17*u); p.lineTo(10*u,12.5f*u); p.lineTo(14*u,15.5f*u); p.lineTo(17*u,13*u); p.lineTo(20.5f*u,16.5f*u);
                    break;
                case "at":
                    cv.drawCircle(12*u, 12*u, 4*u, paint);
                    p.moveTo(16*u,8.5f*u); p.lineTo(16*u,15*u); p.quadTo(16*u,17.5f*u,18.5f*u,17*u);
                    p.quadTo(21*u,16.5f*u,21*u,12*u); p.cubicTo(21*u,6.5f*u,17*u,3.5f*u,12*u,3.5f*u);
                    p.cubicTo(7*u,3.5f*u,3.5f*u,7*u,3.5f*u,12*u); p.cubicTo(3.5f*u,17*u,7*u,20.5f*u,12*u,20.5f*u);
                    p.quadTo(15*u,20.5f*u,17.5f*u,19.5f*u);
                    break;
                case "emoji":
                    cv.drawCircle(12*u, 12*u, 8.8f*u, paint);
                    paint.setStyle(Paint.Style.FILL);
                    cv.drawCircle(8.8f*u, 10*u, 1.15f*u, paint);
                    cv.drawCircle(15.2f*u, 10*u, 1.15f*u, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    p.moveTo(7.8f*u,14.2f*u); p.quadTo(12*u,17.8f*u,16.2f*u,14.2f*u);
                    break;
                case "mic":
                    // 抖音语音：胶囊麦克风 + 弧线 + 支架
                    p.addRoundRect(new RectF(9.2f*u, 3*u, 14.8f*u, 13.5f*u), 2.8f*u, 2.8f*u, Path.Direction.CW);
                    p.moveTo(5.8f*u, 10.5f*u); p.cubicTo(5.8f*u, 15.5f*u, 8.6f*u, 18*u, 12*u, 18*u);
                    p.cubicTo(15.4f*u, 18*u, 18.2f*u, 15.5f*u, 18.2f*u, 10.5f*u);
                    p.moveTo(12*u, 18*u); p.lineTo(12*u, 21*u);
                    p.moveTo(8.5f*u, 21*u); p.lineTo(15.5f*u, 21*u);
                    break;
                case "keyboard":
                    // 切换回打字：圆角键盘 + 按键点 + 空格条
                    p.addRoundRect(new RectF(2.8f*u, 6*u, 21.2f*u, 18*u), 2.4f*u, 2.4f*u, Path.Direction.CW);
                    cv.drawPath(p, paint);
                    paint.setStyle(Paint.Style.FILL);
                    for (int r = 0; r < 2; r++) for (int c = 0; c < 5; c++)
                        cv.drawCircle((6.4f + c * 2.8f) * u, (9.6f + r * 3f) * u, 0.85f * u, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    Path space = new Path();
                    space.moveTo(8.5f*u, 15.6f*u); space.lineTo(15.5f*u, 15.6f*u);
                    cv.drawPath(space, paint);
                    return;
                case "pin":
                    // 定位：水滴形 + 中心圆
                    p.moveTo(12*u, 21.2f*u);
                    p.cubicTo(12*u, 21.2f*u, 5.2f*u, 15.2f*u, 5.2f*u, 10.2f*u);
                    p.cubicTo(5.2f*u, 6.2f*u, 8.2f*u, 3.2f*u, 12*u, 3.2f*u);
                    p.cubicTo(15.8f*u, 3.2f*u, 18.8f*u, 6.2f*u, 18.8f*u, 10.2f*u);
                    p.cubicTo(18.8f*u, 15.2f*u, 12*u, 21.2f*u, 12*u, 21.2f*u);
                    cv.drawPath(p, paint);
                    cv.drawCircle(12*u, 10.2f*u, 2.7f*u, paint);
                    return;
                case "thumbtack":
                    // 图钉（评论置顶）：钉头梯形 + 钉身 + 针尖，斜一点像小红书置顶图标
                    p.moveTo(14.5f*u, 3.5f*u); p.lineTo(20.5f*u, 9.5f*u);
                    p.lineTo(16.8f*u, 10.6f*u); p.lineTo(13.4f*u, 13.2f*u);
                    p.lineTo(10.8f*u, 10.6f*u); p.lineTo(13.4f*u, 7.2f*u);
                    p.close();
                    p.moveTo(10.8f*u, 13.2f*u); p.lineTo(4.2f*u, 19.8f*u);
                    break;
                case "brokenheart":
                    p.moveTo(12*u, 20.4f*u);
                    p.cubicTo(7.2f*u, 16.6f*u, 3.9f*u, 13.4f*u, 3.9f*u, 9.7f*u);
                    p.cubicTo(3.9f*u, 6.7f*u, 6.1f*u, 4.6f*u, 8.7f*u, 4.6f*u);
                    p.cubicTo(10.1f*u, 4.6f*u, 11.4f*u, 5.4f*u, 12*u, 6.6f*u);
                    p.cubicTo(12.6f*u, 5.4f*u, 13.9f*u, 4.6f*u, 15.3f*u, 4.6f*u);
                    p.cubicTo(17.9f*u, 4.6f*u, 20.1f*u, 6.7f*u, 20.1f*u, 9.7f*u);
                    p.cubicTo(20.1f*u, 13.4f*u, 16.8f*u, 16.6f*u, 12*u, 20.4f*u);
                    p.close();
                    p.moveTo(12*u,6.6f*u); p.lineTo(10.3f*u,10.5f*u); p.lineTo(13.5f*u,12.5f*u); p.lineTo(11.3f*u,16*u);
                    break;
                case "heart":
                    // 左右完全对称的爱心：两瓣等大、顶部凹口居中、底部尖点居中
                    paint.setStrokeWidth(1.9f * u);
                    p.moveTo(12*u, 20.4f*u);
                    p.cubicTo(7.2f*u, 16.6f*u, 3.9f*u, 13.4f*u, 3.9f*u, 9.7f*u);
                    p.cubicTo(3.9f*u, 6.7f*u, 6.1f*u, 4.6f*u, 8.7f*u, 4.6f*u);
                    p.cubicTo(10.1f*u, 4.6f*u, 11.4f*u, 5.4f*u, 12*u, 6.6f*u);
                    p.cubicTo(12.6f*u, 5.4f*u, 13.9f*u, 4.6f*u, 15.3f*u, 4.6f*u);
                    p.cubicTo(17.9f*u, 4.6f*u, 20.1f*u, 6.7f*u, 20.1f*u, 9.7f*u);
                    p.cubicTo(20.1f*u, 13.4f*u, 16.8f*u, 16.6f*u, 12*u, 20.4f*u);
                    p.close();
                    break;
                case "shield":
                    p.moveTo(12*u, 3*u); p.lineTo(19*u, 5.5f*u); p.lineTo(19*u, 11*u);
                    p.cubicTo(19*u, 16.5f*u, 15.8f*u, 19.6f*u, 12*u, 21*u);
                    p.cubicTo(8.2f*u, 19.6f*u, 5*u, 16.5f*u, 5*u, 11*u);
                    p.lineTo(5*u, 5.5f*u); p.close();
                    p.moveTo(8.8f*u, 11.8f*u); p.lineTo(11.2f*u, 14.2f*u); p.lineTo(15.4f*u, 9.4f*u);
                    break;
                case "ban":
                    cv.drawCircle(12*u, 12*u, 8.6f*u, paint);
                    p.moveTo(6*u, 6*u); p.lineTo(18*u, 18*u);
                    break;
                case "warn":
                    p.moveTo(12*u, 4*u); p.lineTo(21*u, 19.5f*u); p.lineTo(3*u, 19.5f*u); p.close();
                    p.moveTo(12*u, 10*u); p.lineTo(12*u, 14.5f*u);
                    cv.drawPath(p, paint);
                    paint.setStyle(Paint.Style.FILL);
                    cv.drawCircle(12*u, 17*u, 1.05f*u, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    return;
                case "userx":
                    cv.drawCircle(10*u, 8*u, 3.4f*u, paint);
                    p.moveTo(3.5f*u, 20.5f*u); p.cubicTo(4*u, 16.8f*u, 6.8f*u, 14.8f*u, 10*u, 14.8f*u);
                    p.cubicTo(12.2f*u, 14.8f*u, 14.2f*u, 15.8f*u, 15.4f*u, 17.4f*u);
                    p.moveTo(16.5f*u, 16.5f*u); p.lineTo(21*u, 21*u);
                    p.moveTo(21*u, 16.5f*u); p.lineTo(16.5f*u, 21*u);
                    break;
                case "copy":
                    // 复制：两张叠着的圆角纸片
                    p.addRoundRect(new RectF(8.5f*u, 8.5f*u, 20.5f*u, 20.5f*u), 2.2f*u, 2.2f*u, Path.Direction.CW);
                    p.moveTo(15.5f*u, 8.5f*u); p.lineTo(15.5f*u, 5.7f*u);
                    p.quadTo(15.5f*u, 3.5f*u, 13.3f*u, 3.5f*u); p.lineTo(5.7f*u, 3.5f*u);
                    p.quadTo(3.5f*u, 3.5f*u, 3.5f*u, 5.7f*u); p.lineTo(3.5f*u, 13.3f*u);
                    p.quadTo(3.5f*u, 15.5f*u, 5.7f*u, 15.5f*u); p.lineTo(8.5f*u, 15.5f*u);
                    break;
                case "dots":
                    paint.setStyle(Paint.Style.FILL);
                    cv.drawCircle(5*u, 12*u, 1.9f*u, paint);
                    cv.drawCircle(12*u, 12*u, 1.9f*u, paint);
                    cv.drawCircle(19*u, 12*u, 1.9f*u, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case "check":
                    paint.setStrokeWidth(2.6f * u);
                    p.moveTo(4.5f*u, 12.5f*u); p.lineTo(9.5f*u, 17.5f*u); p.lineTo(19.5f*u, 6.5f*u);
                    break;
                case "cancelx":
                    paint.setStrokeWidth(2.6f * u);
                    p.moveTo(6*u, 6*u); p.lineTo(18*u, 18*u);
                    p.moveTo(18*u, 6*u); p.lineTo(6*u, 18*u);
                    break;
                case "warnmark":
                    paint.setStrokeWidth(2.6f * u);
                    p.moveTo(12*u, 4.5f*u); p.lineTo(12*u, 14*u);
                    cv.drawPath(p, paint);
                    paint.setStyle(Paint.Style.FILL);
                    cv.drawCircle(12*u, 18.2f*u, 1.5f*u, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    return;
                case "wxvoiceR":
                case "wxvoiceL": {
                    // 微信语音气泡声波：无圈三道弧，弧口朝头像一侧（自己朝右、对方朝左）；
                    // 静止三道全显；播放中逐道出现（先小弧、再中弧、再大弧，循环），
                    // 硬切换不淡入淡出，就是微信点播时的样子。
                    boolean right = type.equals("wxvoiceR");
                    paint.setStrokeWidth(1.9f * u);
                    float cx = right ? 5.5f * u : 18.5f * u, cy = 12 * u;
                    float[] radii = {3.6f, 6.8f, 10f};
                    for (int i = 0; i < 3; i++) {
                        if (voiceStep >= 0 && i > voiceStep) continue;
                        float r = radii[i] * u;
                        RectF oval = new RectF(cx - r, cy - r, cx + r, cy + r);
                        if (right) cv.drawArc(oval, -52f, 104f, false, paint);
                        else cv.drawArc(oval, 128f, 104f, false, paint);
                    }
                    return;
                }
                case "voicewave": {
                    // 声波：圆圈里三道弧线；播放中三道弧按连续相位平滑明暗流动
                    // （苹果式：正弦+平滑阶跃，无逐格跳变、无突然变淡）
                    cv.drawCircle(12*u, 12*u, 9*u, paint);
                    float[][] arcs = {{9.2f, 8.6f, 11.4f, 15.4f}, {12.4f, 6.8f, 15.6f, 17.2f}, {15.6f, 5.2f, 19.6f, 18.8f}};
                    for (int i = 0; i < 3; i++) {
                        if (voicePhase < 0) paint.setAlpha(255);
                        else {
                            double sv = 0.5 + 0.5 * Math.sin(voicePhase * Math.PI * 2 - i * 1.05);
                            double sm = sv * sv * (3 - 2 * sv);
                            paint.setAlpha((int) (80 + 175 * sm));
                        }
                        Path ap = new Path();
                        ap.moveTo(arcs[i][0]*u, arcs[i][1]*u);
                        ap.quadTo(arcs[i][2]*u, 12*u, arcs[i][0]*u, arcs[i][3]*u);
                        cv.drawPath(ap, paint);
                    }
                    paint.setAlpha(255);
                    return;
                }
                case "plus":
                    paint.setStrokeWidth(2.2f * u);
                    p.moveTo(12*u, 5*u); p.lineTo(12*u, 19*u);
                    p.moveTo(5*u, 12*u); p.lineTo(19*u, 12*u);
                    break;
                case "pluscircle":
                    cv.drawCircle(12*u, 12*u, 9*u, paint);
                    p.moveTo(12*u, 7.5f*u); p.lineTo(12*u, 16.5f*u);
                    p.moveTo(7.5f*u, 12*u); p.lineTo(16.5f*u, 12*u);
                    break;
                case "quote":
                    p.addRoundRect(new RectF(3.5f*u, 5*u, 20.5f*u, 16.5f*u), 3*u, 3*u, Path.Direction.CW);
                    p.moveTo(8*u, 16.5f*u); p.lineTo(6.5f*u, 20.5f*u); p.lineTo(11.5f*u, 16.5f*u);
                    cv.drawPath(p, paint);
                    paint.setStyle(Paint.Style.FILL);
                    cv.drawCircle(9.3f*u, 10.8f*u, 1.15f*u, paint);
                    cv.drawCircle(14.7f*u, 10.8f*u, 1.15f*u, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    return;
                case "sendplane":
                    p.moveTo(21*u, 3.5f*u); p.lineTo(10.5f*u, 14*u);
                    p.moveTo(21*u, 3.5f*u); p.lineTo(14.8f*u, 20.5f*u); p.lineTo(10.5f*u, 14*u); p.lineTo(3.5f*u, 9.8f*u); p.close();
                    break;
                case "edit":
                    p.moveTo(15.5f*u,4.5f*u); p.lineTo(19.5f*u,8.5f*u); p.lineTo(9*u,19*u);
                    p.lineTo(4.5f*u,20*u); p.lineTo(5.5f*u,15.5f*u); p.close();
                    p.moveTo(13.5f*u,6.5f*u); p.lineTo(17.5f*u,10.5f*u);
                    break;
                case "chevron":
                    p.moveTo(9*u, 5*u); p.lineTo(16*u, 12*u); p.lineTo(9*u, 19*u);
                    break;
                case "camera":
                    p.moveTo(7*u, 6*u); p.lineTo(9.5f*u, 3.8f*u); p.lineTo(14.5f*u, 3.8f*u); p.lineTo(17*u, 6*u);
                    p.lineTo(20*u, 6*u); p.quadTo(21.5f*u, 6*u, 21.5f*u, 7.5f*u); p.lineTo(21.5f*u, 17.5f*u);
                    p.quadTo(21.5f*u, 19.5f*u, 19.5f*u, 19.5f*u); p.lineTo(4.5f*u, 19.5f*u);
                    p.quadTo(2.5f*u, 19.5f*u, 2.5f*u, 17.5f*u); p.lineTo(2.5f*u, 7.5f*u);
                    p.quadTo(2.5f*u, 6*u, 4*u, 6*u); p.close();
                    cv.drawCircle(12*u, 13*u, 3.8f*u, paint);
                    paint.setStyle(Paint.Style.FILL); cv.drawCircle(18.6f*u, 9*u, 0.9f*u, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case "file":
                    p.moveTo(6*u, 3*u); p.lineTo(14*u, 3*u); p.lineTo(18.5f*u, 7.5f*u); p.lineTo(18.5f*u, 19.5f*u);
                    p.quadTo(18.5f*u, 21*u, 17*u, 21*u); p.lineTo(7*u, 21*u);
                    p.quadTo(5.5f*u, 21*u, 5.5f*u, 19.5f*u); p.lineTo(5.5f*u, 4.5f*u);
                    p.quadTo(5.5f*u, 3*u, 7*u, 3*u); p.close();
                    p.moveTo(14*u, 3*u); p.lineTo(14*u, 7.5f*u); p.lineTo(18.5f*u, 7.5f*u);
                    p.moveTo(8.5f*u, 12.5f*u); p.lineTo(15.5f*u, 12.5f*u);
                    p.moveTo(8.5f*u, 16*u); p.lineTo(13.5f*u, 16*u);
                    break;
                case "phonefill":
                    // 微信小窗电话图标：实心话筒（描边版在小尺寸下显细显空）
                    paint.setStyle(Paint.Style.FILL);
                    p.moveTo(6.5f*u, 3.5f*u); p.quadTo(5*u, 3.5f*u, 4.2f*u, 5*u);
                    p.cubicTo(3*u, 10*u, 6*u, 15*u, 10*u, 18*u);
                    p.cubicTo(13*u, 20.5f*u, 17*u, 21.5f*u, 19.5f*u, 20.5f*u);
                    p.quadTo(21*u, 19.8f*u, 20.8f*u, 18*u); p.lineTo(20.2f*u, 15.8f*u);
                    p.quadTo(20*u, 14.5f*u, 18.6f*u, 14.2f*u); p.lineTo(15.8f*u, 13.8f*u);
                    p.quadTo(14.6f*u, 13.7f*u, 14*u, 14.7f*u);
                    p.cubicTo(11.8f*u, 12.8f*u, 10.2f*u, 10.8f*u, 9.4f*u, 8.6f*u);
                    p.quadTo(10.4f*u, 8*u, 10.2f*u, 6.8f*u); p.lineTo(9.6f*u, 4.6f*u);
                    p.quadTo(9.3f*u, 3.5f*u, 8*u, 3.5f*u); p.close();
                    cv.drawPath(p, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    return;
                case "phone":
                    p.moveTo(6.5f*u, 3.5f*u); p.quadTo(5*u, 3.5f*u, 4.2f*u, 5*u);
                    p.cubicTo(3*u, 10*u, 6*u, 15*u, 10*u, 18*u);
                    p.cubicTo(13*u, 20.5f*u, 17*u, 21.5f*u, 19.5f*u, 20.5f*u);
                    p.quadTo(21*u, 19.8f*u, 20.8f*u, 18*u); p.lineTo(20.2f*u, 15.8f*u);
                    p.quadTo(20*u, 14.5f*u, 18.6f*u, 14.2f*u); p.lineTo(15.8f*u, 13.8f*u);
                    p.quadTo(14.6f*u, 13.7f*u, 14*u, 14.7f*u);
                    p.cubicTo(11.8f*u, 12.8f*u, 10.2f*u, 10.8f*u, 9.4f*u, 8.6f*u);
                    p.quadTo(10.4f*u, 8*u, 10.2f*u, 6.8f*u); p.lineTo(9.6f*u, 4.6f*u);
                    p.quadTo(9.3f*u, 3.5f*u, 8*u, 3.5f*u); p.close();
                    break;

                case "speaker":
                    p.moveTo(4*u, 9.5f*u); p.lineTo(8*u, 9.5f*u); p.lineTo(14*u, 5*u); p.lineTo(14*u, 19*u);
                    p.lineTo(8*u, 14.5f*u); p.lineTo(4*u, 14.5f*u); p.close();
                    p.moveTo(16.5f*u, 9*u); p.quadTo(18.8f*u, 12*u, 16.5f*u, 15*u);
                    p.moveTo(18.8f*u, 6.8f*u); p.quadTo(22*u, 12*u, 18.8f*u, 17.2f*u);
                    break;
                case "speakeroff":
                    p.moveTo(4*u, 9.5f*u); p.lineTo(8*u, 9.5f*u); p.lineTo(14*u, 5*u); p.lineTo(14*u, 19*u);
                    p.lineTo(8*u, 14.5f*u); p.lineTo(4*u, 14.5f*u); p.close();
                    p.moveTo(16.5f*u, 9.5f*u); p.lineTo(21*u, 14.5f*u);
                    p.moveTo(21*u, 9.5f*u); p.lineTo(16.5f*u, 14.5f*u);
                    break;
                case "nav":
                    p.moveTo(21*u, 3*u); p.lineTo(10.2f*u, 13.8f*u); p.lineTo(13*u, 21*u); p.lineTo(8.6f*u, 15.4f*u);
                    p.lineTo(3*u, 11*u); p.close();
                    p.moveTo(21*u, 3*u); p.lineTo(8.6f*u, 15.4f*u);
                    break;
                case "pip":
                    p.addRoundRect(new RectF(3*u, 5*u, 21*u, 19*u), 2.4f*u, 2.4f*u, Path.Direction.CW);
                    p.addRoundRect(new RectF(12.5f*u, 12.5f*u, 18.5f*u, 16.5f*u), 1.2f*u, 1.2f*u, Path.Direction.CW);
                    break;
                case "flipcam":
                    // 微信翻转摄像头：相机机身+顶部凸起，镜头里两道弧形箭头成圈
                    paint.setStrokeWidth(1.9f * u);
                    p.moveTo(8.2f*u, 7.5f*u); p.lineTo(9.8f*u, 5*u); p.lineTo(14.2f*u, 5*u); p.lineTo(15.8f*u, 7.5f*u);
                    p.addRoundRect(new RectF(2.6f*u, 7.5f*u, 21.4f*u, 19.5f*u), 2.6f*u, 2.6f*u, Path.Direction.CW);
                    // 上弧箭头（顺时针）
                    p.arcTo(new RectF(8.2f*u, 9.7f*u, 15.8f*u, 17.3f*u), -115, 140);
                    p.moveTo(15.9f*u, 12.2f*u); p.lineTo(15.55f*u, 15.1f*u); p.lineTo(13.1f*u, 13.9f*u);
                    // 下弧箭头（顺时针）
                    p.arcTo(new RectF(8.2f*u, 9.7f*u, 15.8f*u, 17.3f*u), 65, 140);
                    p.moveTo(8.1f*u, 14.8f*u); p.lineTo(8.45f*u, 11.9f*u); p.lineTo(10.9f*u, 13.1f*u);
                    break;
                case "micoff":
                    p.addRoundRect(new RectF(9.2f*u, 3*u, 14.8f*u, 13.5f*u), 2.8f*u, 2.8f*u, Path.Direction.CW);
                    p.moveTo(5.8f*u, 10.5f*u); p.cubicTo(5.8f*u, 15.5f*u, 8.6f*u, 18*u, 12*u, 18*u);
                    p.cubicTo(15.4f*u, 18*u, 18.2f*u, 15.5f*u, 18.2f*u, 10.5f*u);
                    p.moveTo(12*u, 18*u); p.lineTo(12*u, 21*u);
                    p.moveTo(4.5f*u, 4.5f*u); p.lineTo(19.5f*u, 19.5f*u);
                    break;
                case "trash":
                    p.moveTo(4.5f*u, 6.5f*u); p.lineTo(19.5f*u, 6.5f*u);
                    p.moveTo(9.5f*u, 6.5f*u); p.lineTo(9.5f*u, 4*u); p.lineTo(14.5f*u, 4*u); p.lineTo(14.5f*u, 6.5f*u);
                    p.moveTo(6.5f*u, 6.5f*u); p.lineTo(7.5f*u, 19.5f*u); p.quadTo(7.6f*u, 20.5f*u, 8.6f*u, 20.5f*u);
                    p.lineTo(15.4f*u, 20.5f*u); p.quadTo(16.4f*u, 20.5f*u, 16.5f*u, 19.5f*u); p.lineTo(17.5f*u, 6.5f*u);
                    p.moveTo(10*u, 10.5f*u); p.lineTo(10.4f*u, 16.5f*u);
                    p.moveTo(14*u, 10.5f*u); p.lineTo(13.6f*u, 16.5f*u);
                    break;
                case "recall":
                    // 撤回：弯箭头往回指
                    p.moveTo(8.5f*u, 5.5f*u); p.lineTo(4.5f*u, 10*u); p.lineTo(8.5f*u, 14.5f*u);
                    p.moveTo(4.5f*u, 10*u); p.lineTo(14*u, 10*u);
                    p.cubicTo(17.5f*u, 10*u, 19.5f*u, 12.5f*u, 19.5f*u, 15.5f*u);
                    p.cubicTo(19.5f*u, 18.5f*u, 17.5f*u, 20.5f*u, 14*u, 20.5f*u); p.lineTo(7*u, 20.5f*u);
                    break;
                case "selecttext":
                    // 选择：T 字 + 两侧选择手柄
                    p.moveTo(7*u, 5*u); p.lineTo(17*u, 5*u);
                    p.moveTo(12*u, 5*u); p.lineTo(12*u, 15*u);
                    cv.drawCircle(6*u, 18.5f*u, 2.2f*u, paint);
                    cv.drawCircle(18*u, 18.5f*u, 2.2f*u, paint);
                    p.moveTo(6*u, 16.3f*u); p.lineTo(6*u, 12*u);
                    p.moveTo(18*u, 16.3f*u); p.lineTo(18*u, 12*u);
                    break;
                case "multi":
                    // 多选：清单 + 勾
                    p.moveTo(10*u, 6*u); p.lineTo(20*u, 6*u);
                    p.moveTo(10*u, 12*u); p.lineTo(20*u, 12*u);
                    p.moveTo(10*u, 18*u); p.lineTo(20*u, 18*u);
                    p.moveTo(3.5f*u, 6*u); p.lineTo(5*u, 7.5f*u); p.lineTo(7.5f*u, 4.5f*u);
                    cv.drawCircle(5.5f*u, 12*u, 1.1f*u, paint);
                    cv.drawCircle(5.5f*u, 18*u, 1.1f*u, paint);
                    break;
                case "longimage":
                    // 生成长图：竖长图框 + 山景 + 底部横线
                    p.addRoundRect(new RectF(6.5f*u, 2.5f*u, 17.5f*u, 21.5f*u), 1.8f*u, 1.8f*u, Path.Direction.CW);
                    cv.drawCircle(10*u, 7.5f*u, 1.4f*u, paint);
                    p.moveTo(7*u, 15*u); p.lineTo(10.5f*u, 11*u); p.lineTo(13*u, 13.5f*u);
                    p.lineTo(15*u, 11.8f*u); p.lineTo(17*u, 14*u);
                    p.moveTo(9.5f*u, 18.5f*u); p.lineTo(14.5f*u, 18.5f*u);
                    break;
                case "play":
                    paint.setStyle(Paint.Style.FILL);
                    p.moveTo(8*u, 5*u); p.lineTo(19*u, 12*u); p.lineTo(8*u, 19*u); p.close();
                    break;
                case "pause":
                    paint.setStyle(Paint.Style.FILL);
                    p.addRoundRect(new RectF(6.5f*u, 5*u, 10.5f*u, 19*u), 1.2f*u, 1.2f*u, Path.Direction.CW);
                    p.addRoundRect(new RectF(13.5f*u, 5*u, 17.5f*u, 19*u), 1.2f*u, 1.2f*u, Path.Direction.CW);
                    break;
                case "fullscreen":
                    paint.setStrokeWidth(2.1f * u);
                    p.moveTo(4*u, 9*u); p.lineTo(4*u, 4*u); p.lineTo(9*u, 4*u);
                    p.moveTo(15*u, 4*u); p.lineTo(20*u, 4*u); p.lineTo(20*u, 9*u);
                    p.moveTo(20*u, 15*u); p.lineTo(20*u, 20*u); p.lineTo(15*u, 20*u);
                    p.moveTo(9*u, 20*u); p.lineTo(4*u, 20*u); p.lineTo(4*u, 15*u);
                    break;
                case "fullscreenexit":
                    paint.setStrokeWidth(2.1f * u);
                    p.moveTo(9*u, 4*u); p.lineTo(9*u, 9*u); p.lineTo(4*u, 9*u);
                    p.moveTo(20*u, 9*u); p.lineTo(15*u, 9*u); p.lineTo(15*u, 4*u);
                    p.moveTo(15*u, 20*u); p.lineTo(15*u, 15*u); p.lineTo(20*u, 15*u);
                    p.moveTo(4*u, 15*u); p.lineTo(9*u, 15*u); p.lineTo(9*u, 20*u);
                    break;
                case "video":
                    p.moveTo(4*u, 7*u); p.lineTo(15*u, 7*u); p.quadTo(16.5f*u, 7*u, 16.5f*u, 8.5f*u);
                    p.lineTo(16.5f*u, 15.5f*u); p.quadTo(16.5f*u, 17*u, 15*u, 17*u); p.lineTo(4*u, 17*u);
                    p.quadTo(2.5f*u, 17*u, 2.5f*u, 15.5f*u); p.lineTo(2.5f*u, 8.5f*u); p.quadTo(2.5f*u, 7*u, 4*u, 7*u);
                    p.moveTo(16.5f*u, 10.5f*u); p.lineTo(21*u, 7.5f*u); p.lineTo(21*u, 16.5f*u); p.lineTo(16.5f*u, 13.5f*u);
                    break;
            }
            cv.drawPath(p, paint);
        }
    }

    static class Post { long id, ts, editedTs; String title, body, author, kind, tags, location, price = "", media = "", moderation = "", appealReason = "", reportReason = ""; int color, likes, favs, reportCount; boolean liked, faved, pinned; }
    static class AdminItem { long id; String kind, title, author, detail; }
    static class Comment { long id, parent, ts; String author, body, location, media = "", replyTo = ""; int likes, dislikes, dur; boolean liked, disliked, priv, pinned, devBot; }
    static class Msg { long id, ts; String body; boolean mine; String kind = "text"; String media = ""; int dur = 0; String sender = ""; }
    static class Notice { String actor = "", action = "", body = "", title = ""; long postId = 0, ts = 0; }
    static class Group { String code = "", name = "", owner = "", announcement = ""; long createdTs = 0; boolean muted = false; }

    class Db extends SQLiteOpenHelper {
        Db(Context c) { super(c, "forum.db", null, 18); }
        public void onCreate(SQLiteDatabase d) {
            d.execSQL("CREATE TABLE posts(id INTEGER PRIMARY KEY,title TEXT,body TEXT,author TEXT,kind TEXT,tags TEXT,location TEXT,color INTEGER,likes INTEGER,favs INTEGER,liked INTEGER,faved INTEGER,pending INTEGER,ts INTEGER,media TEXT DEFAULT '',moderation TEXT DEFAULT '',appeal_reason TEXT DEFAULT '',report_reason TEXT DEFAULT '',report_count INTEGER DEFAULT 0,edited_ts INTEGER DEFAULT 0,price TEXT DEFAULT '',pinned INTEGER DEFAULT 0)");
            d.execSQL("CREATE TABLE comments(id INTEGER PRIMARY KEY,post INTEGER,author TEXT,body TEXT,likes INTEGER,liked INTEGER,priv INTEGER,ts INTEGER,dislikes INTEGER DEFAULT 0,disliked INTEGER DEFAULT 0,parent INTEGER DEFAULT 0,location TEXT DEFAULT '',media TEXT DEFAULT '',dur INTEGER DEFAULT 0,reply_to TEXT DEFAULT '',pinned INTEGER DEFAULT 0,dev_bot INTEGER DEFAULT 0)");
            d.execSQL("CREATE TABLE profiles(nick TEXT PRIMARY KEY,gender TEXT,age TEXT,uid TEXT,bio TEXT,birthday TEXT DEFAULT '',avatar TEXT DEFAULT '',report_count INTEGER DEFAULT 0,report_reasons TEXT DEFAULT '',sanction_type TEXT DEFAULT '',sanction_until INTEGER DEFAULT 0,phone TEXT DEFAULT '',dev_bot INTEGER DEFAULT 0)");
            d.execSQL("CREATE TABLE messages(id INTEGER PRIMARY KEY,owner TEXT,peer TEXT,body TEXT,mine INTEGER,ts INTEGER,kind TEXT DEFAULT 'text',media TEXT DEFAULT '',dur INTEGER DEFAULT 0)");
            d.execSQL("CREATE TABLE accounts(nick TEXT PRIMARY KEY,pin TEXT,admin INTEGER)");
            d.execSQL("CREATE TABLE follows(a TEXT,b TEXT,PRIMARY KEY(a,b))");
            d.execSQL("CREATE TABLE meta(k TEXT PRIMARY KEY,v TEXT)");
            d.execSQL("CREATE TABLE admin_items(id INTEGER PRIMARY KEY,kind TEXT,title TEXT,author TEXT,detail TEXT,status TEXT DEFAULT 'open',ts INTEGER)");
            d.execSQL("CREATE TABLE groups(code TEXT PRIMARY KEY,name TEXT,owner TEXT,announcement TEXT DEFAULT '',created_ts INTEGER,muted INTEGER DEFAULT 0)");
            d.execSQL("CREATE TABLE group_members(code TEXT,nick TEXT,alias TEXT DEFAULT '',joined_ts INTEGER,PRIMARY KEY(code,nick))");
            d.execSQL("CREATE TABLE post_reactions(actor TEXT,post INTEGER,kind TEXT,ts INTEGER,PRIMARY KEY(actor,post,kind))");
            seed(d);
        }
        public void onUpgrade(SQLiteDatabase d, int o, int n) {
            if (o < 18) {
                // v114 开发者模式：标记机器人评论/机器人资料，评论减少时优先删机器人评论
                try { d.execSQL("ALTER TABLE comments ADD COLUMN dev_bot INTEGER DEFAULT 0"); } catch (Exception ignored) {}
                try { d.execSQL("ALTER TABLE profiles ADD COLUMN dev_bot INTEGER DEFAULT 0"); } catch (Exception ignored) {}
            }
            if (o < 17) {
                // v108 评论置顶：每帖一条，长按评论置顶
                try { d.execSQL("ALTER TABLE comments ADD COLUMN pinned INTEGER DEFAULT 0"); } catch (Exception ignored) {}
            }
            if (o < 16) {
                // v107 小红书式回复：记下这条回复是回给谁的，显示「回复 某某：内容」
                try { d.execSQL("ALTER TABLE comments ADD COLUMN reply_to TEXT DEFAULT ''"); } catch (Exception ignored) {}
            }
            if (o < 15) {
                d.execSQL("CREATE TABLE IF NOT EXISTS post_reactions(actor TEXT,post INTEGER,kind TEXT,ts INTEGER,PRIMARY KEY(actor,post,kind))");
                // 旧版全局 liked/faved 不知道是谁点的，迁移为 actor='' 历史记录保留状态
                d.execSQL("INSERT OR IGNORE INTO post_reactions(actor,post,kind,ts) SELECT '',id,'like',0 FROM posts WHERE liked=1");
                d.execSQL("INSERT OR IGNORE INTO post_reactions(actor,post,kind,ts) SELECT '',id,'fav',0 FROM posts WHERE faved=1");
            }
            if (o < 14) {
                d.execSQL("CREATE TABLE IF NOT EXISTS groups(code TEXT PRIMARY KEY,name TEXT,owner TEXT,announcement TEXT DEFAULT '',created_ts INTEGER,muted INTEGER DEFAULT 0)");
                d.execSQL("CREATE TABLE IF NOT EXISTS group_members(code TEXT,nick TEXT,alias TEXT DEFAULT '',joined_ts INTEGER,PRIMARY KEY(code,nick))");
            }
            if (o < 13) {
                try { d.execSQL("ALTER TABLE profiles ADD COLUMN phone TEXT DEFAULT ''"); } catch (Exception ignored) {}
            }
            if (o < 12) {
                try { d.execSQL("ALTER TABLE posts ADD COLUMN pinned INTEGER DEFAULT 0"); } catch (Exception ignored) {}
            }
            if (o < 11) {
                try { d.execSQL("ALTER TABLE posts ADD COLUMN price TEXT DEFAULT ''"); } catch (Exception ignored) {}
            }
            if (o < 10) {
                try { d.execSQL("ALTER TABLE posts ADD COLUMN edited_ts INTEGER DEFAULT 0"); } catch (Exception ignored) {}
            }
            if (o < 9) {
                try { d.execSQL("ALTER TABLE comments ADD COLUMN media TEXT DEFAULT ''"); } catch (Exception ignored) {}
                try { d.execSQL("ALTER TABLE comments ADD COLUMN dur INTEGER DEFAULT 0"); } catch (Exception ignored) {}
            }
            if (o < 8) {
                String[] postCols = {"moderation TEXT DEFAULT ''", "appeal_reason TEXT DEFAULT ''", "report_reason TEXT DEFAULT ''", "report_count INTEGER DEFAULT 0"};
                for (String colDef : postCols) {
                    try { d.execSQL("ALTER TABLE posts ADD COLUMN " + colDef); } catch (Exception ignored) {}
                }
                String[] profCols = {"report_count INTEGER DEFAULT 0", "report_reasons TEXT DEFAULT ''", "sanction_type TEXT DEFAULT ''", "sanction_until INTEGER DEFAULT 0"};
                for (String colDef : profCols) {
                    try { d.execSQL("ALTER TABLE profiles ADD COLUMN " + colDef); } catch (Exception ignored) {}
                }
                d.execSQL("CREATE TABLE IF NOT EXISTS admin_items(id INTEGER PRIMARY KEY,kind TEXT,title TEXT,author TEXT,detail TEXT,status TEXT DEFAULT 'open',ts INTEGER)");
                seedAdmin(d);
            }
            if (o < 7) {
                try { d.execSQL("ALTER TABLE profiles ADD COLUMN birthday TEXT DEFAULT ''"); } catch (Exception ignored) {}
                try { d.execSQL("ALTER TABLE profiles ADD COLUMN avatar TEXT DEFAULT ''"); } catch (Exception ignored) {}
            }
            if (o < 6) {
                try { d.execSQL("ALTER TABLE messages ADD COLUMN kind TEXT DEFAULT 'text'"); } catch (Exception ignored) {}
                try { d.execSQL("ALTER TABLE messages ADD COLUMN media TEXT DEFAULT ''"); } catch (Exception ignored) {}
                try { d.execSQL("ALTER TABLE messages ADD COLUMN dur INTEGER DEFAULT 0"); } catch (Exception ignored) {}
            }
            if (o < 5) { try { d.execSQL("ALTER TABLE posts ADD COLUMN media TEXT DEFAULT ''"); } catch (Exception ignored) {} }
            if (o < 2) insertRows(d, EXTRA_ROWS, true);
            if (o < 3) {
                try { d.execSQL("ALTER TABLE comments ADD COLUMN dislikes INTEGER DEFAULT 0"); } catch (Exception ignored) {}
                try { d.execSQL("ALTER TABLE comments ADD COLUMN disliked INTEGER DEFAULT 0"); } catch (Exception ignored) {}
                try { d.execSQL("ALTER TABLE comments ADD COLUMN parent INTEGER DEFAULT 0"); } catch (Exception ignored) {}
                d.execSQL("CREATE TABLE IF NOT EXISTS profiles(nick TEXT PRIMARY KEY,gender TEXT,age TEXT,uid TEXT,bio TEXT)");
                seedProfiles(d); seedComments(d);
            }
            if (o < 4) {
                try { d.execSQL("ALTER TABLE comments ADD COLUMN location TEXT DEFAULT ''"); } catch (Exception ignored) {}
                d.execSQL("UPDATE comments SET location='示例城市' WHERE author LIKE '示例同学%' AND (location IS NULL OR location='')");
                // 补一条示例回复，让「展开 N 条回复」在示例帖里能看到（按正文去重）
                Cursor e = d.rawQuery("SELECT 1 FROM comments WHERE body='示例回复：可以小刀，私信聊。'", null);
                boolean exists = e.moveToFirst(); e.close();
                if (!exists) {
                    Cursor pc = d.rawQuery("SELECT c.id,c.post FROM comments c JOIN posts p ON p.id=c.post WHERE p.title='出闲置自行车' AND c.parent=0 ORDER BY c.id LIMIT 1", null);
                    if (pc.moveToFirst()) {
                        ContentValues v = new ContentValues();
                        v.put("post", pc.getLong(1)); v.put("author", "示例同学·小雨"); v.put("body", "示例回复：可以小刀，私信聊。");
                        v.put("likes", 1); v.put("liked", 0); v.put("priv", 0); v.put("dislikes", 0); v.put("disliked", 0);
                        v.put("parent", pc.getLong(0)); v.put("location", "示例城市"); v.put("ts", System.currentTimeMillis() - 2 * 3600000L);
                        d.insert("comments", null, v);
                    }
                    pc.close();
                }
            }
        }

        final Object[][] EXTRA_ROWS = {
            {"出闲置台灯", "示例数据：宿舍台灯，九成新，楼下自提。", "示例同学·小周", "二手交易", 0xFF7FB069, 8},
            {"出二手显示器", "示例数据：24寸显示器，宿舍自提。", "示例同学·大刘", "二手交易", 0xFF6C9BC5, 15},
            {"出九成新耳机", "示例数据：头戴耳机，音质正常。", "示例同学·阿哲", "二手交易", 0xFF9B8EC4, 11},
            {"出闲置自行车", "示例数据：校园代步车，刹车灵敏。", "示例同学·小雨", "二手交易", 0xFFE08E79, 19},
            {"丢了一把宿舍钥匙", "示例数据：钥匙串上有蓝色挂件。", "示例同学·小周", "寻物启事", 0xFFF2C14E, 3},
            {"捡到校园卡一张", "示例数据：放在二食堂服务台。", "示例同学·小林", "失物招领", 0xFF5B8E7D, 7},
            {"求代取快递", "示例数据：菜鸟驿站到6号宿舍楼，有偿。", "示例同学·阿哲", "互助求助", 0xFF6C9BC5, 5},
            {"求拼单奶茶", "示例数据：第二杯半价，宿舍楼下拼。", "示例同学·小雨", "互助求助", 0xFFE08E79, 14},
            {"求借充电宝", "示例数据：下午上课借用两小时。", "示例同学·大刘", "互助求助", 0xFF7FB069, 2},
            {"图书馆的清晨", "示例数据：六点半的图书馆，阳光正好。", "示例同学·小雨", "帖子", 0xFF6C9BC5, 42},
            {"食堂新窗口测评", "示例数据：二食堂新开的窗口，味道不错。", "示例同学·大刘", "帖子", 0xFFF2C14E, 26},
            {"操场夜跑打卡", "示例数据：今晚五公里，风很舒服。", "示例同学·阿哲", "帖子", 0xFF5B8E7D, 18},
            {"宿舍阳台的花开了", "示例数据：养了半年的花终于开了。", "示例同学·小周", "帖子", 0xFFE08E79, 31},
            {"期末复习互助小组", "示例数据：课程内容一起复习，互相提问。", "示例同学·小林", "帖子", 0xFF9B8EC4, 23},
            {"校园里的猫学长", "示例数据：图书馆门口的猫，又在晒太阳。", "示例同学·小雨", "帖子", 0xFF7FB069, 56},
            {"周末去江边骑行", "示例数据：示例江边骑行，路线分享。", "示例同学·大刘", "帖子", 0xFF6C9BC5, 17},
            {"新学期社团招新", "示例数据：摄影社招新，欢迎来玩。", "示例同学·小周", "帖子", 0xFFF2C14E, 12},
        };
        void insertRows(SQLiteDatabase d, Object[][] rows, boolean skipExisting) {
            for (Object[] r : rows) {
                if (skipExisting) {
                    Cursor e = d.rawQuery("SELECT 1 FROM posts WHERE title=?", new String[]{(String) r[0]});
                    boolean exists = e.moveToFirst(); e.close();
                    if (exists) continue;
                }
                ContentValues v = new ContentValues();
                v.put("title", (String) r[0]); v.put("body", (String) r[1]); v.put("author", (String) r[2]);
                v.put("kind", (String) r[3]); v.put("tags", "示例"); v.put("location", "");
                v.put("color", (Integer) r[4]); v.put("likes", (Integer) r[5]); v.put("favs", 0);
                v.put("liked", 0); v.put("faved", 0); v.put("pending", 0); v.put("ts", System.currentTimeMillis());
                d.insert("posts", null, v);
            }
        }
        void seed(SQLiteDatabase d) {
            Object[][] rows = {
                {"出九成新课程教材", "示例数据：大一课程教材，笔记不多，宿舍楼下自提。", "示例同学·小林", "二手交易", 0xFF7FB069, 12},
                {"求游戏搭子", "示例数据：想找个一起玩游戏的搭子，晚上开黑。", "示例同学·阿哲", "帖子", 0xFF9B8EC4, 28},
                {"图书馆丢了校园卡", "示例数据：昨晚在三楼自习区，卡套是蓝色的。", "示例同学·小雨", "寻物启事", 0xFF5B8E7D, 6},
                {"食堂捡到一把伞", "示例数据：黑色折叠伞，放在一食堂失物处。", "示例同学·大刘", "失物招领", 0xFFF2C14E, 9},
                {"求拼单打印复习资料", "示例数据：课程复习资料一起打印便宜点。", "示例同学·小周", "互助求助", 0xFF6C9BC5, 4},
                {"校园的晚霞", "示例数据：示例江边随手拍，今天云很好看。", "示例同学·小林", "帖子", 0xFFE08E79, 35},
            };
            for (Object[] r : rows) {
                ContentValues v = new ContentValues();
                v.put("title", (String) r[0]); v.put("body", (String) r[1]); v.put("author", (String) r[2]);
                v.put("kind", (String) r[3]); v.put("tags", "示例"); v.put("location", "");
                v.put("color", (Integer) r[4]); v.put("likes", (Integer) r[5]); v.put("favs", 0);
                v.put("liked", 0); v.put("faved", 0); v.put("pending", 0); v.put("ts", System.currentTimeMillis());
                d.insert("posts", null, v);
            }
            insertRows(d, EXTRA_ROWS, false);
            seedProfiles(d); seedComments(d); seedAdmin(d);
            ContentValues m = new ContentValues();
            m.put("owner", ""); m.put("peer", "示例同学·小林"); m.put("body", "你好，教材还在吗？（示例私信）"); m.put("mine", 0); m.put("ts", System.currentTimeMillis());
            d.insert("messages", null, m);
        }

        // 审核台示例数据：申诉/举报各一条，用户管理收被举报满10次的示例用户（标注示例）
        void seedAdmin(SQLiteDatabase d) {
            Cursor e = d.rawQuery("SELECT COUNT(*) FROM admin_items", null);
            int n = e.moveToFirst() ? e.getInt(0) : 0; e.close();
            if (n == 0) {
                Object[][] rows = {
                    {"appeal", "示例申诉：出闲置台灯被打回", "示例同学·小周", "申诉理由：示例数据，照片是自己拍的，没有违规。"},
                    {"report", "示例举报：疑似广告刷屏帖", "示例同学·阿哲", "举报理由：示例数据，疑似广告刷屏。"},
                };
                for (Object[] r : rows) {
                    ContentValues v = new ContentValues();
                    v.put("kind", (String) r[0]); v.put("title", (String) r[1]);
                    v.put("author", (String) r[2]); v.put("detail", (String) r[3]);
                    v.put("status", "open"); v.put("ts", System.currentTimeMillis());
                    d.insert("admin_items", null, v);
                }
            }
            Object[][] users = {
                {"刷屏君（示例）", 12, "广告刷屏、重复发帖", "", 0L},
                {"话痨君（示例）", 10, "刷屏、辱骂攻击", "mute", System.currentTimeMillis() + 2L * 86400000L},
                {"违规君（示例）", 15, "广告刷屏、不实信息", "ban", -1L},
            };
            for (Object[] u : users) {
              try {
                ContentValues v = new ContentValues();
                v.put("nick", (String) u[0]); v.put("gender", ""); v.put("age", "");
                v.put("uid", "" + (100000 + Math.abs(((String) u[0]).hashCode()) % 900000));
                v.put("bio", "示例用户，审核台演示用。");
                v.put("report_count", (Integer) u[1]); v.put("report_reasons", (String) u[2]);
                v.put("sanction_type", (String) u[3]); v.put("sanction_until", (Long) u[4]);
                d.insertWithOnConflict("profiles", null, v, SQLiteDatabase.CONFLICT_IGNORE);
              } catch (Exception ignored) {}
            }
        }
        void seedProfiles(SQLiteDatabase d) {
            Object[][] rows = {
                {"示例同学·小林", "女", "19", "100101", "示例同学，喜欢拍照和晚霞。"},
                {"示例同学·阿哲", "男", "20", "100102", "示例同学，喜欢玩游戏。"},
                {"示例同学·小雨", "女", "19", "100103", "示例同学，图书馆常驻。"},
                {"示例同学·大刘", "男", "21", "100104", "示例同学，爱骑行爱夜跑。"},
                {"示例同学·小周", "女", "20", "100105", "示例同学，阳台种花。"},
            };
            for (Object[] r : rows) {
                ContentValues v = new ContentValues();
                v.put("nick", (String) r[0]); v.put("gender", (String) r[1]); v.put("age", (String) r[2]);
                v.put("uid", (String) r[3]); v.put("bio", (String) r[4]);
                d.insertWithOnConflict("profiles", null, v, SQLiteDatabase.CONFLICT_IGNORE);
            }
        }
        void seedComments(SQLiteDatabase d) {
            Cursor e = d.rawQuery("SELECT COUNT(*) FROM comments", null);
            int n = e.moveToFirst() ? e.getInt(0) : 0; e.close();
            if (n > 0) return;
            String[][] rows = {
                {"出闲置自行车", "示例同学·大刘", "示例评论：车况怎么样，刹车灵吗？", "6"},
                {"出闲置自行车", "示例同学·小雨", "示例回复：刹车刚换过，很灵。", "3"},
                {"出闲置自行车", "示例同学·小雨", "示例回复：可以小刀，私信聊。", "1"},
                {"出闲置自行车", "示例同学·小周", "示例评论：能便宜点吗？", "2"},
                {"校园的晚霞", "示例同学·小雨", "示例评论：这也太好看了吧！", "18"},
                {"校园的晚霞", "示例同学·阿哲", "示例评论：在哪拍的？", "5"},
                {"求游戏搭子", "示例同学·大刘", "示例评论：我也玩，带我一个。", "9"},
            };
            long now = System.currentTimeMillis();
            Map<String, Long> firstId = new HashMap<>();
            for (int i = 0; i < rows.length; i++) {
                Cursor pc = d.rawQuery("SELECT id FROM posts WHERE title=? LIMIT 1", new String[]{rows[i][0]});
                if (!pc.moveToFirst()) { pc.close(); continue; }
                long pid = pc.getLong(0); pc.close();
                ContentValues v = new ContentValues();
                v.put("post", pid); v.put("author", rows[i][1]); v.put("body", rows[i][2]);
                v.put("likes", Integer.parseInt(rows[i][3])); v.put("liked", 0); v.put("priv", 0);
                v.put("dislikes", 0); v.put("disliked", 0);
                v.put("location", "示例城市");
                v.put("parent", rows[i][2].contains("示例回复") && firstId.containsKey(rows[i][0]) ? firstId.get(rows[i][0]) : 0);
                v.put("ts", now - (rows.length - i) * 3600000L);
                long cid = d.insert("comments", null, v);
                if (!firstId.containsKey(rows[i][0])) firstId.put(rows[i][0], cid);
            }
        }
        String[] profile(String name) {
            Cursor c = getReadableDatabase().rawQuery("SELECT gender,age,uid,bio,birthday,avatar,phone FROM profiles WHERE nick=?", new String[]{name});
            if (c.moveToFirst()) {
                String birthday = nz(c.getString(4));
                String age = nz(c.getString(1));
                if (!birthday.isEmpty()) {
                    try {
                        String[] parts = birthday.split("-");
                        java.util.Calendar now = java.util.Calendar.getInstance();
                        int years = now.get(java.util.Calendar.YEAR) - Integer.parseInt(parts[0]);
                        int month = now.get(java.util.Calendar.MONTH) + 1;
                        int day = now.get(java.util.Calendar.DAY_OF_MONTH);
                        if (month < Integer.parseInt(parts[1]) || (month == Integer.parseInt(parts[1]) && day < Integer.parseInt(parts[2]))) years--;
                        age = "" + Math.max(0, years);
                    } catch (Exception ignored) {}
                }
                String[] r = {nz(c.getString(0)), age, nz(c.getString(2)), nz(c.getString(3)), birthday, nz(c.getString(5)), nz(c.getString(6))};
                c.close(); return r;
            }
            c.close();
            String uid = "" + (100000 + Math.abs(name.hashCode()) % 900000);
            return new String[]{"", "", uid, "", "", "", ""};
        }
        java.util.List<String[]> accounts() {
            java.util.List<String[]> out = new ArrayList<>();
            Cursor c = getReadableDatabase().rawQuery("SELECT nick,admin FROM accounts ORDER BY admin DESC, nick", null);
            while (c.moveToNext()) out.add(new String[]{c.getString(0), "" + c.getInt(1)});
            c.close(); return out;
        }
        void saveInvite(String code) {
            ContentValues v = new ContentValues(); v.put("k", "invite"); v.put("v", code);
            getWritableDatabase().insertWithOnConflict("meta", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        }
        String updateProfile(String oldNick, String newNick, String gender, String bio, String birthday, String avatar, String phone, String newUid) {
            // v102：ID 自己改，先校验再动任何数据，校验不过整单不保存
            String uid = newUid == null ? "" : newUid.trim();
            if (uid.isEmpty()) return "ID不能为空";
            if (uid.length() < 4 || uid.length() > 20) return "ID要4到20位";
            if (!uid.matches("[A-Za-z0-9_]+")) return "ID只能用字母、数字和下划线";
            SQLiteDatabase d = getWritableDatabase();
            Cursor uc = d.rawQuery("SELECT nick FROM profiles WHERE uid=? COLLATE NOCASE AND nick<>?", new String[]{uid, oldNick});
            boolean uidTaken = uc.moveToFirst(); uc.close();
            if (uidTaken) return "这个ID已被占用，换一个试试";
            // 没建资料行的账号显示的是自动生成ID，也不能撞
            for (String[] acc : accounts()) {
                if (!acc[0].equals(oldNick) && profile(acc[0])[2].equalsIgnoreCase(uid)) return "这个ID已被占用，换一个试试";
            }
            if (!oldNick.equals(newNick)) {
                Cursor e = d.rawQuery("SELECT 1 FROM accounts WHERE nick=?", new String[]{newNick});
                boolean exists = e.moveToFirst(); e.close();
                if (exists) return "这个昵称已被占用";
                d.execSQL("UPDATE accounts SET nick=? WHERE nick=?", new Object[]{newNick, oldNick});
                d.execSQL("UPDATE posts SET author=? WHERE author=?", new Object[]{newNick, oldNick});
                d.execSQL("UPDATE comments SET author=? WHERE author=?", new Object[]{newNick, oldNick});
                d.execSQL("UPDATE comments SET reply_to=? WHERE reply_to=?", new Object[]{newNick, oldNick});
                d.execSQL("UPDATE follows SET a=? WHERE a=?", new Object[]{newNick, oldNick});
                d.execSQL("UPDATE follows SET b=? WHERE b=?", new Object[]{newNick, oldNick});
                d.execSQL("UPDATE messages SET owner=? WHERE owner=?", new Object[]{newNick, oldNick});
                d.execSQL("UPDATE messages SET peer=? WHERE peer=?", new Object[]{newNick, oldNick});
                d.execSQL("UPDATE profiles SET nick=? WHERE nick=?", new Object[]{newNick, oldNick});
                try { d.execSQL("UPDATE post_reactions SET actor=? WHERE actor=?", new Object[]{newNick, oldNick}); } catch (Exception ignored) {}
                try {
                    d.execSQL("UPDATE groups SET owner=? WHERE owner=?", new Object[]{newNick, oldNick});
                    d.execSQL("UPDATE group_members SET nick=? WHERE nick=?", new Object[]{newNick, oldNick});
                } catch (Exception ignored) {}
            }
            ContentValues v = new ContentValues();
            v.put("nick", newNick); v.put("gender", gender); v.put("bio", bio); v.put("uid", uid);
            v.put("birthday", birthday == null ? "" : birthday);
            v.put("avatar", avatar == null ? "" : avatar);
            v.put("phone", phone == null ? "" : phone.trim());
            Cursor c = d.rawQuery("SELECT uid FROM profiles WHERE nick=?", new String[]{newNick});
            if (c.moveToFirst()) {
                c.close();
                d.update("profiles", v, "nick=?", new String[]{newNick});
            } else {
                c.close();
                v.put("age", "");
                d.insert("profiles", null, v);
            }
            avatarPathCache.remove(oldNick);
            avatarPathCache.put(newNick, avatar == null ? "" : avatar); // v101 改昵称/换头像后缓存同步
            return null;
        }
        String nz(String s) { return s == null ? "" : s; }
        int[] profileStats(String name) {
            int[] out = new int[3];
            Cursor c = getReadableDatabase().rawQuery("SELECT COALESCE(SUM(likes),0) FROM posts WHERE author=?", new String[]{name});
            out[0] = c.moveToFirst() ? c.getInt(0) : 0; c.close();
            c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM follows WHERE a=?", new String[]{name});
            out[1] = c.moveToFirst() ? c.getInt(0) : 0; c.close();
            c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM follows WHERE b=?", new String[]{name});
            out[2] = c.moveToFirst() ? c.getInt(0) : 0; c.close();
            return out;
        }
        List<Post> profilePosts(String name, int type, boolean isMe) {
            List<Post> out = new ArrayList<>();
            String where; String[] args;
            if (type == 0) { where = "author=?"; args = new String[]{name}; }
            else if (!isMe) return out;
            else {
                where = "id IN (SELECT post FROM post_reactions WHERE kind=? AND (actor=? OR actor=''))";
                args = new String[]{type == 1 ? "like" : "fav", name};
            }
            Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM posts WHERE pending=0 AND " + where + " ORDER BY pinned DESC, id DESC", args);
            while (c.moveToNext()) out.add(read(c)); c.close(); return out;
        }
        int commentCount(long post) {
            Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM comments WHERE post=? AND priv=0", new String[]{"" + post});
            int n = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return n;
        }
        Post read(Cursor c) {
            Post p = new Post(); p.id = c.getLong(0); p.title = c.getString(1); p.body = c.getString(2);
            p.author = c.getString(3); p.kind = c.getString(4); p.tags = c.getString(5); p.location = c.getString(6);
            p.color = c.getInt(7); p.likes = c.getInt(8); p.favs = c.getInt(9); p.liked = c.getInt(10) == 1; p.faved = c.getInt(11) == 1;
            p.media = c.getColumnCount() > 12 ? nz(c.getString(12)) : "";
            if (c.getColumnCount() > 16) {
                p.moderation = nz(c.getString(13)); p.appealReason = nz(c.getString(14));
                p.reportReason = nz(c.getString(15)); p.reportCount = c.getInt(16);
            }
            if (c.getColumnCount() > 18) { p.ts = c.getLong(17); p.editedTs = c.getLong(18); }
            if (c.getColumnCount() > 19) p.price = nz(c.getString(19));
            if (c.getColumnCount() > 20) p.pinned = c.getInt(20) == 1;
            // v105 个人点赞/收藏状态按当前账号（旧历史记录 actor='' 也算已点，取消即清）
            try { p.liked = hasReaction(me(), p.id, "like"); p.faved = hasReaction(me(), p.id, "fav"); }
            catch (Exception ignored) {}
            return p;
        }
        static final String COLS = "id,title,body,author,kind,tags,location,color,likes,favs,liked,faved,media,moderation,appeal_reason,report_reason,report_count,ts,edited_ts,price,pinned";
        List<Post> posts(String kind, String q, String followingOf) {
            List<Post> out = new ArrayList<>();
            StringBuilder sql = new StringBuilder("SELECT " + COLS + " FROM posts WHERE pending=0");
            List<String> args = new ArrayList<>();
            if (kind != null) { sql.append(" AND kind=?"); args.add(kind); }
            if (q != null && !q.isEmpty()) { sql.append(" AND (title LIKE ? OR body LIKE ? OR author LIKE ? OR tags LIKE ? OR location LIKE ? OR kind LIKE ? OR author IN (SELECT nick FROM profiles WHERE uid LIKE ?))"); for (int i = 0; i < 7; i++) args.add("%" + q + "%"); }
            if (followingOf != null) { sql.append(" AND author IN (SELECT b FROM follows WHERE a=?)"); args.add(followingOf); }
            sql.append(" ORDER BY pinned DESC, id DESC");
            Cursor c = getReadableDatabase().rawQuery(sql.toString(), args.toArray(new String[0]));
            while (c.moveToNext()) out.add(read(c)); c.close(); return out;
        }
        int countKind(String kind) {
            Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM posts WHERE pending=0 AND kind=?", new String[]{kind});
            int n = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return n;
        }
        Post post(long id) {
            Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM posts WHERE id=?", new String[]{"" + id});
            Post p = c.moveToFirst() ? read(c) : null; c.close(); return p;
        }
        void addPost(String t, String b, String author, String kind, String tags, String loc, boolean pending, String media, String price) {
            ContentValues v = new ContentValues();
            v.put("title", t); v.put("body", b); v.put("author", author); v.put("kind", kind);
            v.put("tags", tags); v.put("location", loc); v.put("color", 0xFF7FB069);
            v.put("likes", 0); v.put("favs", 0); v.put("liked", 0); v.put("faved", 0);
            v.put("pending", pending ? 1 : 0); v.put("ts", System.currentTimeMillis()); v.put("edited_ts", 0);
            v.put("media", media == null ? "" : media); v.put("price", price == null ? "" : price);
            getWritableDatabase().insert("posts", null, v);
        }
        void updatePost(long id, String t, String b, String kind, String tags, String loc, String media, String price) {
            ContentValues v = new ContentValues();
            v.put("title", t); v.put("body", b); v.put("kind", kind);
            v.put("tags", tags); v.put("location", loc); v.put("media", media == null ? "" : media);
            v.put("price", price == null ? "" : price);
            v.put("edited_ts", System.currentTimeMillis());
            getWritableDatabase().update("posts", v, "id=?", new String[]{"" + id});
        }
        void deletePost(long id) { getWritableDatabase().delete("posts", "id=?", new String[]{"" + id}); }
        int commentReplyCount(long id) {
            Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM comments WHERE parent=?", new String[]{"" + id});
            int n = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return n;
        }
        // v106 删评论：主评论连同它的回复一起删，回复只删自己；评论数/消息分区都从 comments 表算，自动跟新
        void deleteComment(long id) {
            SQLiteDatabase d = getWritableDatabase();
            d.delete("comments", "parent=?", new String[]{"" + id});
            d.delete("comments", "id=?", new String[]{"" + id});
        }
        // v108 置顶评论：每帖只留一条，先清掉本帖旧置顶再设新的；取消则只清自己
        void setCommentPinned(long post, long id, boolean pinned) {
            SQLiteDatabase d = getWritableDatabase();
            d.execSQL("UPDATE comments SET pinned=0 WHERE post=?", new Object[]{post});
            if (pinned) d.execSQL("UPDATE comments SET pinned=1 WHERE id=? AND post=?", new Object[]{id, post});
        }
        void setPinned(long id, boolean pinned) {
            ContentValues v = new ContentValues(); v.put("pinned", pinned ? 1 : 0);
            getWritableDatabase().update("posts", v, "id=?", new String[]{"" + id});
        }
        // v105 点赞/收藏按账号记录是谁操作的（post_reactions），切换账号后
        // 作者在消息页「点赞/收藏」分区能看到是谁；旧版全局 liked/faved
        // 迁移为 actor='' 的历史记录，取消时一并清掉。
        boolean hasReaction(String actor, long post, String kind) {
            Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM post_reactions WHERE post=? AND kind=? AND (actor=? OR actor='')",
                new String[]{"" + post, kind, actor == null ? "" : actor});
            boolean r = c.moveToFirst(); c.close(); return r;
        }
        void toggleReaction(long id, String actor, String kind) {
            String a = actor == null ? "" : actor;
            SQLiteDatabase d = getWritableDatabase();
            if (hasReaction(a, id, kind)) {
                d.delete("post_reactions", "post=? AND kind=? AND (actor=? OR actor='')",
                    new String[]{"" + id, kind, a});
                d.execSQL("like".equals(kind)
                    ? "UPDATE posts SET likes=MAX(0,likes-1) WHERE id=?"
                    : "UPDATE posts SET favs=MAX(0,favs-1) WHERE id=?", new Object[]{id});
            } else {
                ContentValues v = new ContentValues();
                v.put("actor", a); v.put("post", id); v.put("kind", kind);
                v.put("ts", System.currentTimeMillis());
                d.insertWithOnConflict("post_reactions", null, v, SQLiteDatabase.CONFLICT_IGNORE);
                d.execSQL("like".equals(kind)
                    ? "UPDATE posts SET likes=likes+1 WHERE id=?"
                    : "UPDATE posts SET favs=favs+1 WHERE id=?", new Object[]{id});
            }
            // posts.liked/faved 保留为「有人点过」兼容标记，个人状态以 post_reactions 为准
            d.execSQL("UPDATE posts SET liked=CASE WHEN EXISTS(SELECT 1 FROM post_reactions WHERE post=? AND kind='like') THEN 1 ELSE 0 END,"
                + " faved=CASE WHEN EXISTS(SELECT 1 FROM post_reactions WHERE post=? AND kind='fav') THEN 1 ELSE 0 END WHERE id=?",
                new Object[]{id, id, id});
        }
        void toggleLike(long id, String actor) { toggleReaction(id, actor, "like"); }
        void toggleFav(long id, String actor) { toggleReaction(id, actor, "fav"); }

        // v105 消息页四分区数据：新的关注/评论/点赞/收藏，全部按当前账号隔离。
        List<Notice> notices(String me, String section) {
            List<Notice> out = new ArrayList<>();
            if (me == null || me.isEmpty()) return out;
            if ("新的关注".equals(section)) {
                Cursor c = getReadableDatabase().rawQuery(
                    "SELECT a FROM follows WHERE b=? ORDER BY rowid DESC", new String[]{me});
                while (c.moveToNext()) {
                    Notice n = new Notice();
                    n.actor = nz(c.getString(0)); n.action = "关注了你";
                    out.add(n);
                }
                c.close();
            } else if ("评论".equals(section)) {
                Cursor c = getReadableDatabase().rawQuery(
                    "SELECT c.author,c.body,c.media,c.ts,p.id,p.title,c.parent FROM comments c JOIN posts p ON p.id=c.post"
                    + " WHERE c.author<>? AND (p.author=? OR c.parent IN (SELECT id FROM comments WHERE author=?) OR c.reply_to=?"
                    + " OR c.body LIKE '%@' || ? || ' %' OR c.body LIKE '%@' || ?)"
                    + " AND (c.priv=0 OR p.author=? OR c.author=?) ORDER BY c.ts DESC,c.id DESC",
                    new String[]{me, me, me, me, me, me, me, me});
                while (c.moveToNext()) {
                    Notice n = new Notice();
                    n.actor = nz(c.getString(0));
                    String body = nz(c.getString(1)).trim(), media = nz(c.getString(2)).trim();
                    n.body = !body.isEmpty() ? body : !media.isEmpty() ? "[照片/视频/语音]" : "";
                    n.ts = c.getLong(3); n.postId = c.getLong(4); n.title = nz(c.getString(5));
                    n.action = c.getLong(6) > 0 ? "回复了你" : "评论了你的帖子";
                    out.add(n);
                }
                c.close();
            } else {
                String kind = "点赞".equals(section) ? "like" : "fav";
                Cursor c = getReadableDatabase().rawQuery(
                    "SELECT r.actor,r.ts,p.id,p.title FROM post_reactions r JOIN posts p ON p.id=r.post"
                    + " WHERE r.kind=? AND p.author=? AND r.actor<>'' AND r.actor<>? ORDER BY r.ts DESC,r.rowid DESC",
                    new String[]{kind, me, me});
                while (c.moveToNext()) {
                    Notice n = new Notice();
                    n.actor = nz(c.getString(0)); n.ts = c.getLong(1);
                    n.postId = c.getLong(2); n.title = nz(c.getString(3));
                    n.action = "like".equals(kind) ? "点赞了你的帖子" : "收藏了你的帖子";
                    out.add(n);
                }
                c.close();
                // 旧版点赞/收藏没记录是谁：按帖子汇总显示历史总数，不冒充具体的人
                c = getReadableDatabase().rawQuery(
                    "SELECT p.id,p.title," + ("like".equals(kind) ? "p.likes" : "p.favs")
                    + " FROM posts p WHERE p.author=? AND EXISTS(SELECT 1 FROM post_reactions r"
                    + " WHERE r.post=p.id AND r.kind=? AND r.actor='') ORDER BY p.id DESC",
                    new String[]{me, kind});
                while (c.moveToNext()) {
                    Notice n = new Notice();
                    n.actor = ""; n.postId = c.getLong(0); n.title = nz(c.getString(1));
                    n.action = ("like".equals(kind) ? "这篇帖子共收到 " : "这篇帖子共被收藏 ")
                        + c.getInt(2) + ("like".equals(kind) ? " 个赞（旧版未记录是谁）" : " 次（旧版未记录是谁）");
                    out.add(n);
                }
                c.close();
            }
            return out;
        }
        List<Comment> comments(long post, String viewer, String postAuthor, int sort) {
            List<Comment> out = new ArrayList<>();
            String order = sort == 1 ? "ts DESC" : sort == 2 ? "likes DESC, id" : "id";
            Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,author,body,likes,liked,priv,ts,dislikes,disliked,parent,location,media,dur,reply_to,pinned,dev_bot FROM comments WHERE post=? ORDER BY " + order,
                new String[]{"" + post});
            while (c.moveToNext()) {
                Comment cm = new Comment(); cm.id = c.getLong(0); cm.author = c.getString(1); cm.body = c.getString(2);
                cm.likes = c.getInt(3); cm.liked = c.getInt(4) == 1; cm.priv = c.getInt(5) == 1;
                cm.ts = c.getLong(6); cm.dislikes = c.getInt(7); cm.disliked = c.getInt(8) == 1; cm.parent = c.getLong(9); cm.location = nz(c.getString(10));
                cm.media = nz(c.getString(11)); cm.dur = c.getInt(12); cm.replyTo = nz(c.getString(13)); cm.pinned = c.getInt(14) == 1; cm.devBot = c.getInt(15) == 1;
                if (cm.priv && !viewer.equals(cm.author) && !viewer.equals(postAuthor)) continue;
                out.add(cm);
            } c.close(); return out;
        }
        void addComment(long post, String author, String body, boolean priv, long parent) {
            addComment(post, author, body, priv, parent, "", "", 0);
        }
        void addComment(long post, String author, String body, boolean priv, long parent, String location, String media, int dur) {
            addComment(post, author, body, priv, parent, location, media, dur, "");
        }
        void addComment(long post, String author, String body, boolean priv, long parent, String location, String media, int dur, String replyTo) {
            ContentValues v = new ContentValues();
            v.put("post", post); v.put("author", author); v.put("body", body);
            v.put("likes", 0); v.put("liked", 0); v.put("priv", priv ? 1 : 0); v.put("ts", System.currentTimeMillis());
            v.put("dislikes", 0); v.put("disliked", 0); v.put("parent", parent);
            v.put("location", location == null ? "" : location);
            v.put("media", media == null ? "" : media); v.put("dur", dur); v.put("reply_to", parent > 0 && replyTo != null ? replyTo : "");
            getWritableDatabase().insert("comments", null, v);
        }
        // v114 开发者模式数据层
        List<Post> allPostsForDev() {
            List<Post> out = new ArrayList<>();
            Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM posts ORDER BY id DESC", null);
            while (c.moveToNext()) out.add(read(c));
            c.close(); return out;
        }
        void devBegin() { getWritableDatabase().beginTransaction(); }
        void devCommit() { getWritableDatabase().setTransactionSuccessful(); }
        void devEnd() { getWritableDatabase().endTransaction(); }
        void devSetCounts(long post, int likes, int favs) {
            ContentValues v = new ContentValues();
            v.put("likes", Math.max(0, likes)); v.put("favs", Math.max(0, favs));
            getWritableDatabase().update("posts", v, "id=?", new String[]{"" + post});
        }
        long devInsertBotComment(long post, String author, String body, long parent, String replyTo,
                                 String location, int likes, long ts) {
            ContentValues v = new ContentValues();
            v.put("post", post); v.put("author", author); v.put("body", body);
            v.put("likes", Math.max(0, likes)); v.put("liked", 0); v.put("priv", 0); v.put("ts", ts);
            v.put("dislikes", 0); v.put("disliked", 0); v.put("parent", parent);
            v.put("location", location == null ? "" : location);
            v.put("media", ""); v.put("dur", 0);
            v.put("reply_to", parent > 0 && replyTo != null ? replyTo : "");
            v.put("pinned", 0); v.put("dev_bot", 1);
            return getWritableDatabase().insert("comments", null, v);
        }
        // 评论减少：删到正好 target 条（公开评论口径，与详情底部评论数一致）。
        // 优先删机器人评论、非置顶、最新；删主评论时连同回复一起算条数，
        // 保证删完计数精确且不留孤儿回复。
        int devDeleteExcessComments(long post, int target) {
            SQLiteDatabase d = getWritableDatabase();
            int deleted = 0;
            while (true) {
                Cursor cc = d.rawQuery("SELECT COUNT(*) FROM comments WHERE post=? AND priv=0", new String[]{"" + post});
                int cur = cc.moveToFirst() ? cc.getInt(0) : 0; cc.close();
                int excess = cur - target;
                if (excess <= 0) break;
                Cursor c = d.rawQuery(
                    "SELECT id,(SELECT COUNT(*) FROM comments r WHERE r.parent=comments.id AND r.priv=0) FROM comments"
                    + " WHERE post=? AND priv=0 ORDER BY dev_bot DESC, pinned ASC, id DESC",
                    new String[]{"" + post});
                long pick = -1;
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    int subtree = 1 + c.getInt(1);
                    if (subtree <= excess) { pick = id; break; }
                }
                c.close();
                if (pick < 0) break; // 理论上总有单条回复可删，兜底防死循环
                Cursor rc = d.rawQuery("SELECT COUNT(*) FROM comments WHERE parent=? AND priv=0", new String[]{"" + pick});
                int replies = rc.moveToFirst() ? rc.getInt(0) : 0; rc.close();
                d.delete("comments", "parent=?", new String[]{"" + pick});
                d.delete("comments", "id=?", new String[]{"" + pick});
                deleted += 1 + replies;
            }
            return deleted;
        }
        List<String> devBotNicks() {
            List<String> out = new ArrayList<>();
            try {
                Cursor c = getReadableDatabase().rawQuery("SELECT nick FROM profiles WHERE dev_bot=1 ORDER BY nick", null);
                while (c.moveToNext()) out.add(nz(c.getString(0)));
                c.close();
            } catch (Exception ignored) {}
            return out;
        }

        int devBotCommentCount() {
            try {
                Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM comments WHERE dev_bot=1", null);
                int n = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return n;
            } catch (Exception e) { return 0; }
        }
        java.util.List<Comment> devAllComments(long post) {
            java.util.List<Comment> out = new ArrayList<>();
            Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,parent,author,body,dev_bot,reply_to FROM comments WHERE post=? AND priv=0 ORDER BY id ASC",
                new String[]{"" + post});
            while (c.moveToNext()) {
                Comment cm = new Comment();
                cm.id = c.getLong(0); cm.parent = c.getLong(1);
                cm.author = nz(c.getString(2)); cm.body = nz(c.getString(3));
                cm.devBot = c.getInt(4) == 1; cm.replyTo = nz(c.getString(5));
                out.add(cm);
            }
            c.close(); return out;
        }
        void devUpdateCommentBody(long id, String body) {
            ContentValues v = new ContentValues(); v.put("body", body);
            getWritableDatabase().update("comments", v, "id=?", new String[]{"" + id});
        }
        void devUpdateCommentAuthor(long id, String author, String replyTo) {
            ContentValues v = new ContentValues();
            v.put("author", author); v.put("reply_to", replyTo == null ? "" : replyTo);
            getWritableDatabase().update("comments", v, "id=?", new String[]{"" + id});
        }
        boolean devPostHasBotComments(long post) {
            try {
                Cursor c = getReadableDatabase().rawQuery(
                    "SELECT 1 FROM comments WHERE post=? AND dev_bot=1 LIMIT 1", new String[]{"" + post});
                boolean r = c.moveToFirst(); c.close(); return r;
            } catch (Exception e) { return false; }
        }
        void devSetBotAvatar(String nick, String avatar) {
            ContentValues v = new ContentValues(); v.put("avatar", avatar);
            getWritableDatabase().update("profiles", v, "nick=?", new String[]{nick});
        }
        void devRenameBot(String oldNick, String newNick) {
            SQLiteDatabase d = getWritableDatabase();
            d.beginTransaction();
            try {
                String[][] updates = {
                    {"profiles", "nick"}, {"comments", "author"}, {"comments", "reply_to"},
                    {"posts", "author"}, {"follows", "a"}, {"follows", "b"},
                    {"messages", "owner"}, {"messages", "peer"},
                    {"post_reactions", "actor"}, {"group_members", "nick"}, {"groups", "owner"}
                };
                for (String[] u : updates) {
                    try {
                        ContentValues v = new ContentValues(); v.put(u[1], newNick);
                        d.update(u[0], v, u[1] + "=?", new String[]{oldNick});
                    } catch (Exception ignored) {}
                }
                d.setTransactionSuccessful();
            } finally { d.endTransaction(); }
        }
        boolean devNickTaken(String nick) {
            Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM profiles WHERE nick=? UNION SELECT 1 FROM accounts WHERE nick=?",
                new String[]{nick, nick});
            boolean r = c.moveToFirst(); c.close(); return r;
        }
        boolean devUidTaken(String uid) {
            Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM profiles WHERE uid=? COLLATE NOCASE", new String[]{uid});
            boolean r = c.moveToFirst(); c.close(); return r;
        }
        void devEnsureBotProfile(String nick, String gender, String age, String uid, String bio, String avatar) {
            SQLiteDatabase d = getWritableDatabase();
            Cursor c = d.rawQuery("SELECT avatar FROM profiles WHERE nick=?", new String[]{nick});
            if (c.moveToFirst()) {
                String oldAvatar = nz(c.getString(0)); c.close();
                ContentValues v = new ContentValues();
                v.put("dev_bot", 1);
                if (avatar != null && !avatar.isEmpty() && (oldAvatar.isEmpty() || !new java.io.File(oldAvatar).exists()))
                    v.put("avatar", avatar);
                d.update("profiles", v, "nick=?", new String[]{nick});
            } else {
                c.close();
                ContentValues v = new ContentValues();
                v.put("nick", nick); v.put("gender", gender == null ? "" : gender);
                v.put("age", age == null ? "" : age); v.put("uid", uid == null ? "" : uid);
                v.put("bio", bio == null ? "" : bio); v.put("birthday", "");
                v.put("avatar", avatar == null ? "" : avatar); v.put("phone", ""); v.put("dev_bot", 1);
                d.insertWithOnConflict("profiles", null, v, SQLiteDatabase.CONFLICT_IGNORE);
            }
        }
        java.util.List<String> mentionCandidates(String me) {
            java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
            Cursor c = getReadableDatabase().rawQuery("SELECT b FROM follows WHERE a=?", new String[]{me});
            while (c.moveToNext()) set.add(c.getString(0));
            c.close();
            c = getReadableDatabase().rawQuery("SELECT nick FROM accounts ORDER BY nick", null);
            while (c.moveToNext()) set.add(c.getString(0));
            c.close();
            c = getReadableDatabase().rawQuery("SELECT nick FROM profiles ORDER BY nick", null);
            while (c.moveToNext()) set.add(c.getString(0));
            c.close();
            set.remove(me);
            return new ArrayList<>(set);
        }
        void toggleCommentLike(long id) {
            getWritableDatabase().execSQL(
              "UPDATE comments SET likes=likes+CASE WHEN liked=1 THEN -1 ELSE 1 END, dislikes=dislikes-CASE WHEN liked=0 AND disliked=1 THEN 1 ELSE 0 END, disliked=CASE WHEN liked=0 THEN 0 ELSE disliked END, liked=1-liked WHERE id=?",
              new Object[]{id});
        }
        void toggleCommentDislike(long id) {
            getWritableDatabase().execSQL(
              "UPDATE comments SET dislikes=dislikes+CASE WHEN disliked=1 THEN -1 ELSE 1 END, likes=likes-CASE WHEN disliked=0 AND liked=1 THEN 1 ELSE 0 END, liked=CASE WHEN disliked=0 THEN 0 ELSE liked END, disliked=1-disliked WHERE id=?",
              new Object[]{id});
        }
        boolean isFollowing(String a, String b) {
            Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM follows WHERE a=? AND b=?", new String[]{a, b});
            boolean r = c.moveToFirst(); c.close(); return r;
        }
        void toggleFollow(String a, String b) {
            if (isFollowing(a, b)) getWritableDatabase().delete("follows", "a=? AND b=?", new String[]{a, b});
            else { ContentValues v = new ContentValues(); v.put("a", a); v.put("b", b); getWritableDatabase().insert("follows", null, v); }
        }
        void removeFollow(String a, String b) {
            getWritableDatabase().delete("follows", "a=? AND b=?", new String[]{a, b});
        }
        boolean mutual(String a, String b) { return isFollowing(a, b) && isFollowing(b, a); }
        List<String> relations(String me, boolean following) {
            List<String> out = new ArrayList<>();
            Cursor c = getReadableDatabase().rawQuery(
                following ? "SELECT b FROM follows WHERE a=?" : "SELECT a FROM follows WHERE b=?", new String[]{me});
            while (c.moveToNext()) out.add(c.getString(0));
            c.close(); return out;
        }
        // 本地四号互通（娱乐版）：四个账号在同一手机共用 messages 表。
        // 一条私信只存一行：owner=发送者账号，peer=接收者账号，mine=1。
        // 任一账号打开会话时同时查自己发出的和对方发给自己的，按当前账号判断左右气泡，
        // 所以 A 发给 B 后切到 B 能看到，B 回复后切回 A 也能看到；四号两两如此。
        // 示例私信 owner='' 保留旧行为。删除/清空只对当前账号隐藏，不删对方那份；撤回双方同步。
        long chatClearTs(String owner, String peer) {
            return prefs == null ? 0L : prefs.getLong(acctKeyFor(owner, "chat_clear_ts_", peer), 0L);
        }
        long chatClearId(String owner, String peer) {
            return prefs == null ? 0L : prefs.getLong(acctKeyFor(owner, "chat_clear_id_", peer), 0L);
        }
        java.util.Set<String> chatDeletedIds(String owner, String peer) {
            if (prefs == null) return new java.util.HashSet<>();
            java.util.Set<String> set = prefs.getStringSet(acctKeyFor(owner, "chat_deleted_ids_", peer), null);
            return set == null ? new java.util.HashSet<>() : new java.util.HashSet<>(set);
        }
        boolean chatVisible(String owner, String peer, long id, long ts) {
            long cts = chatClearTs(owner, peer), cid = chatClearId(owner, peer);
            if (ts < cts || (ts == cts && id <= cid)) return false;
            return !chatDeletedIds(owner, peer).contains("" + id);
        }
        List<String> peers(String owner) {
            // 消息界面显示所有好友（我关注的 + 关注我的）以及有过聊天的人；
            // 对方发给我的会话也出现（本地四号互通）；删除/不显示只影响当前账号，
            // 直到有新消息（addMessage 清除双方标记）才重新显示。
            java.util.LinkedHashMap<String, Long> lastTs = new java.util.LinkedHashMap<>();
            Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,owner,peer,ts FROM messages WHERE owner=? OR peer=? OR owner='' ORDER BY ts,id",
                new String[]{owner, owner});
            while (c.moveToNext()) {
                long id = c.getLong(0); String rowOwner = nz(c.getString(1)); String rowPeer = nz(c.getString(2)); long ts = c.getLong(3);
                String other = rowOwner.equals(owner) ? rowPeer : rowOwner.isEmpty() ? rowPeer : rowOwner;
                if (other.isEmpty() || other.equals(owner)) continue;
                if (!chatVisible(owner, other, id, ts)) continue;
                Long old = lastTs.get(other);
                if (old == null || ts > old) lastTs.put(other, ts);
            }
            c.close();
            // v103 群聊也进消息列表：我加入的群都出现，最后一条时间参与排序
            for (String gc : myGroupCodes(owner)) {
                String key = groupKey(gc);
                Cursor gc2 = getReadableDatabase().rawQuery(
                    "SELECT id,ts FROM messages WHERE peer=? ORDER BY ts,id", new String[]{key});
                long gLast = 0;
                while (gc2.moveToNext()) {
                    if (chatVisible(owner, key, gc2.getLong(0), gc2.getLong(1))) gLast = gc2.getLong(1);
                }
                gc2.close();
                if (gLast > 0) lastTs.put(key, gLast);
                else if (!lastTs.containsKey(key)) lastTs.put(key, 0L);
            }
            java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>(lastTs.keySet());
            all.addAll(relations(owner, true));
            all.addAll(relations(owner, false));
            if (all.isEmpty()) all.add("示例同学·小林");
            List<String> out = new ArrayList<>();
            for (String peer : all) {
                if (peer == null || peer.isEmpty() || peer.equals(owner)) continue;
                if (prefs != null && prefs.getBoolean(acctKeyFor(owner, "deleted_chat_", peer), false)) continue;
                out.add(peer);
            }
            java.util.Collections.sort(out, (a, b) ->
                Long.compare(lastTs.containsKey(b) ? lastTs.get(b) : 0L,
                             lastTs.containsKey(a) ? lastTs.get(a) : 0L));
            return out;
        }
        long lastMessageTs(String owner, String peer) {
            List<Msg> list = messages(owner, peer);
            return list.isEmpty() ? 0L : list.get(list.size() - 1).ts;
        }
        String lastMessage(String owner, String peer) {
            List<Msg> list = messages(owner, peer);
            if (list.isEmpty()) return "";
            Msg m = list.get(list.size() - 1);
            String rawBody = m.body == null ? "" : m.body;
            if (rawBody.startsWith("\u0001Q\u0001")) {
                int sep = rawBody.indexOf('\u0001', 3);
                if (sep >= 0) rawBody = rawBody.substring(sep + 1);
            }
            String text = "voice".equals(m.kind) ? "[语音]" : "image".equals(m.kind) ? "[照片]" : "video".equals(m.kind) ? "[视频]"
                : "location".equals(m.kind) ? "[位置] " + rawBody
                : "file".equals(m.kind) ? "[文件] " + rawBody
                : "recall".equals(m.kind) ? (m.mine ? "你撤回了一条消息" : (isGroupPeer(peer) ? groupMemberDisplay(peer, m.sender) : peer) + "撤回了一条消息")
                : "call".equals(m.kind) ? "已取消" : "forward".equals(m.kind) ? "[帖子] " + rawBody
                : "merged".equals(m.kind) ? "[聊天记录] " + mergedTitleOf(rawBody) : rawBody;
            if (isGroupPeer(peer) && !"system".equals(m.kind) && !"recall".equals(m.kind))
                return (m.mine ? "我" : groupMemberDisplay(peer, m.sender)) + "：" + text;
            return text;
        }
        List<Msg> messages(String owner, String peer) {
            List<Msg> out = new ArrayList<>();
            boolean group = isGroupPeer(peer);
            Cursor c = group
                ? getReadableDatabase().rawQuery(
                    "SELECT id,owner,body,mine,kind,media,dur,ts FROM messages WHERE peer=? ORDER BY ts,id",
                    new String[]{peer})
                : getReadableDatabase().rawQuery(
                    "SELECT id,owner,body,mine,kind,media,dur,ts FROM messages"
                        + " WHERE (owner=? AND peer=?) OR (owner=? AND peer=?) OR (owner='' AND peer=?)"
                        + " ORDER BY ts,id",
                    new String[]{owner, peer, peer, owner, peer});
            while (c.moveToNext()) {
                Msg m = new Msg(); m.id = c.getLong(0);
                String rowOwner = nz(c.getString(1));
                m.body = c.getString(2);
                // 群聊：owner=发送者，peer=群键；谁发的谁右气泡，切换账号互看。
                // 私信：对方账号发来的行 owner=对方、mine=1，切到我这边就是左气泡；
                // 旧的模拟来信 owner=我、mine=0 仍是左气泡；示例 owner='' 按原 mine。
                m.sender = group ? rowOwner : rowOwner.equals(peer) ? peer : rowOwner.isEmpty() ? peer : owner;
                m.mine = group ? rowOwner.equals(owner) : rowOwner.equals(peer) ? false : c.getInt(3) == 1;
                m.kind = nz(c.getString(4)); if (m.kind.isEmpty()) m.kind = "text";
                m.media = nz(c.getString(5)); m.dur = c.getInt(6); m.ts = c.getLong(7);
                if (chatVisible(owner, peer, m.id, m.ts)) out.add(m);
            }
            c.close(); return out;
        }
        int myMessageCount(String owner, String peer) {
            Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM messages WHERE owner=? AND peer=? AND mine=1", new String[]{owner, peer});
            int n = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return n;
        }
        void addMessage(String owner, String peer, String body, boolean mine) {
            addMessage(owner, peer, body, mine, "text", "", 0);
        }
        void addMessage(String owner, String peer, String body, boolean mine, String kind, String media, int dur) {
            ContentValues v = new ContentValues();
            v.put("owner", owner); v.put("peer", peer); v.put("body", body);
            v.put("mine", mine ? 1 : 0); v.put("ts", System.currentTimeMillis());
            v.put("kind", kind); v.put("media", media == null ? "" : media); v.put("dur", dur);
            getWritableDatabase().insert("messages", null, v);
            if (prefs != null && isGroupPeer(peer)) {
                // 群聊新消息：其他成员都标未读并重新显示，切换到任一成员账号都能看到
                SharedPreferences.Editor ed = prefs.edit();
                for (String[] mem : groupMembers(groupCodeOf(peer))) {
                    ed.remove(acctKeyFor(mem[0], "deleted_chat_", peer))
                      .remove(acctKeyFor(mem[0], "hidden_chat_", peer));
                    if (!mem[0].equals(owner)) {
                        ed.putBoolean(acctKeyFor(mem[0], "unread_chat_", peer), true);
                        ed.putInt(acctKeyFor(mem[0], "unread_count_", peer),
                            Math.max(1, prefs.getInt(acctKeyFor(mem[0], "unread_count_", peer), 0) + 1));
                    }
                }
                ed.apply();
            } else if (prefs != null) {
                // 新消息让双方的会话都重新显示；接收方账号标未读，
                // 切到接收方账号时消息列表能看到未读，进聊天后自动已读。
                String sender = mine ? owner : peer;
                String recipient = mine ? peer : owner;
                SharedPreferences.Editor ed = prefs.edit()
                    .remove(acctKeyFor(owner, "deleted_chat_", peer))
                    .remove(acctKeyFor(owner, "hidden_chat_", peer))
                    .remove(acctKeyFor(peer, "deleted_chat_", owner))
                    .remove(acctKeyFor(peer, "hidden_chat_", owner));
                if (!sender.equals(recipient)) {
                    ed.putBoolean(acctKeyFor(recipient, "unread_chat_", sender), true);
                    ed.putInt(acctKeyFor(recipient, "unread_count_", sender),
                        Math.max(1, prefs.getInt(acctKeyFor(recipient, "unread_count_", sender), 0) + 1));
                }
                ed.apply();
            }
        }
        void clearMessages(String owner, String peer) {
            // 只清当前账号看到的记录：记下清空时点，共享行保留，对方账号仍能看到。
            long maxTs = 0, maxId = 0;
            Cursor c = isGroupPeer(peer)
                ? getReadableDatabase().rawQuery(
                    "SELECT COALESCE(MAX(ts),0),COALESCE(MAX(id),0) FROM messages WHERE peer=?",
                    new String[]{peer})
                : getReadableDatabase().rawQuery(
                    "SELECT COALESCE(MAX(ts),0),COALESCE(MAX(id),0) FROM messages"
                        + " WHERE (owner=? AND peer=?) OR (owner=? AND peer=?) OR (owner='' AND peer=?)",
                    new String[]{owner, peer, peer, owner, peer});
            if (c.moveToFirst()) { maxTs = c.getLong(0); maxId = c.getLong(1); }
            c.close();
            if (prefs != null) prefs.edit()
                .putLong(acctKeyFor(owner, "chat_clear_ts_", peer), Math.max(maxTs, System.currentTimeMillis()))
                .putLong(acctKeyFor(owner, "chat_clear_id_", peer), maxId)
                .remove(acctKeyFor(owner, "unread_chat_", peer)).remove(acctKeyFor(owner, "unread_count_", peer)).apply();
        }
        void deleteMessage(String owner, String peer, long id) {
            // 只删当前账号看到的这一条，对方账号保留。
            if (prefs == null) return;
            java.util.Set<String> set = chatDeletedIds(owner, peer);
            set.add("" + id);
            prefs.edit().putStringSet(acctKeyFor(owner, "chat_deleted_ids_", peer), set).apply();
        }
        void recallMessage(long id) {
            ContentValues v = new ContentValues();
            v.put("kind", "recall"); v.put("body", "撤回了一条消息"); v.put("media", ""); v.put("dur", 0);
            getWritableDatabase().update("messages", v, "id=? AND mine=1", new String[]{"" + id});
        }
        // ---- v103 群聊 ----
        Group groupByCode(String code) {
            String c0 = normalizeGroupCode(code);
            try {
                Cursor c = getReadableDatabase().rawQuery(
                    "SELECT code,name,owner,announcement,created_ts,muted FROM groups WHERE code=?", new String[]{c0});
                Group g = null;
                if (c.moveToFirst()) {
                    g = new Group(); g.code = nz(c.getString(0)); g.name = nz(c.getString(1));
                    g.owner = nz(c.getString(2)); g.announcement = nz(c.getString(3));
                    g.createdTs = c.getLong(4); g.muted = c.getInt(5) == 1;
                }
                c.close(); return g;
            } catch (Exception e) { return null; }
        }
        boolean createGroup(String code, String name, String owner) {
            String c0 = normalizeGroupCode(code);
            if (groupByCode(c0) != null) return false;
            ContentValues v = new ContentValues();
            v.put("code", c0); v.put("name", name); v.put("owner", owner);
            v.put("announcement", ""); v.put("created_ts", System.currentTimeMillis()); v.put("muted", 0);
            getWritableDatabase().insert("groups", null, v);
            addGroupMember(c0, owner);
            return true;
        }
        void addGroupMember(String code, String nick) {
            ContentValues v = new ContentValues();
            v.put("code", normalizeGroupCode(code)); v.put("nick", nick); v.put("alias", "");
            v.put("joined_ts", System.currentTimeMillis());
            getWritableDatabase().insertWithOnConflict("group_members", null, v, SQLiteDatabase.CONFLICT_IGNORE);
        }
        void removeGroupMember(String code, String nick) {
            getWritableDatabase().delete("group_members", "code=? AND nick=?",
                new String[]{normalizeGroupCode(code), nick});
        }
        boolean isGroupMember(String code, String nick) {
            try {
                Cursor c = getReadableDatabase().rawQuery(
                    "SELECT 1 FROM group_members WHERE code=? AND nick=?",
                    new String[]{normalizeGroupCode(code), nick});
                boolean r = c.moveToFirst(); c.close(); return r;
            } catch (Exception e) { return false; }
        }
        java.util.List<String[]> groupMembers(String code) {
            java.util.List<String[]> out = new ArrayList<>();
            try {
                Cursor c = getReadableDatabase().rawQuery(
                    "SELECT nick,alias FROM group_members WHERE code=? ORDER BY joined_ts,nick",
                    new String[]{normalizeGroupCode(code)});
                while (c.moveToNext()) out.add(new String[]{nz(c.getString(0)), nz(c.getString(1))});
                c.close();
            } catch (Exception ignored) {}
            return out;
        }
        int groupMemberCount(String code) { return groupMembers(code).size(); }
        String groupAlias(String code, String nick) {
            for (String[] m : groupMembers(code)) if (m[0].equals(nick)) return m[1].trim();
            return "";
        }
        java.util.List<String> myGroupCodes(String nick) {
            java.util.List<String> out = new ArrayList<>();
            if (nick == null || nick.isEmpty()) return out;
            try {
                Cursor c = getReadableDatabase().rawQuery(
                    "SELECT code FROM group_members WHERE nick=? ORDER BY joined_ts", new String[]{nick});
                while (c.moveToNext()) out.add(nz(c.getString(0)));
                c.close();
            } catch (Exception ignored) {}
            return out;
        }
        void renameGroup(String code, String name) {
            ContentValues v = new ContentValues(); v.put("name", name);
            getWritableDatabase().update("groups", v, "code=?", new String[]{normalizeGroupCode(code)});
        }
        void setGroupAnnouncement(String code, String text) {
            ContentValues v = new ContentValues(); v.put("announcement", text == null ? "" : text);
            getWritableDatabase().update("groups", v, "code=?", new String[]{normalizeGroupCode(code)});
        }
        void setGroupMuted(String code, boolean muted) {
            ContentValues v = new ContentValues(); v.put("muted", muted ? 1 : 0);
            getWritableDatabase().update("groups", v, "code=?", new String[]{normalizeGroupCode(code)});
        }
        void setGroupAlias(String code, String nick, String alias) {
            ContentValues v = new ContentValues(); v.put("alias", alias == null ? "" : alias.trim());
            getWritableDatabase().update("group_members", v, "code=? AND nick=?",
                new String[]{normalizeGroupCode(code), nick});
        }
        void deleteGroup(String code) {
            String c0 = normalizeGroupCode(code);
            getWritableDatabase().delete("group_members", "code=?", new String[]{c0});
            getWritableDatabase().delete("groups", "code=?", new String[]{c0});
        }
        String register(String nick, String pin, String invite) {
            SQLiteDatabase d = getWritableDatabase();
            Cursor c = d.rawQuery("SELECT COUNT(*) FROM accounts", null);
            int count = c.moveToFirst() ? c.getInt(0) : 0; c.close();
            if (count >= 4) return "宿舍 Beta 已满 4 人";
            Cursor e = d.rawQuery("SELECT 1 FROM accounts WHERE nick=?", new String[]{nick});
            boolean exists = e.moveToFirst(); e.close();
            if (exists) return "这个昵称已被注册";
            if (count == 0) {
                if (invite.isEmpty()) return "第一个账号要设置宿舍邀请码";
                ContentValues mv = new ContentValues(); mv.put("k", "invite"); mv.put("v", invite);
                d.insert("meta", null, mv);
            } else {
                Cursor ic = d.rawQuery("SELECT v FROM meta WHERE k='invite'", null);
                String saved = ic.moveToFirst() ? ic.getString(0) : ""; ic.close();
                if (!saved.equals(invite)) return "邀请码不对";
            }
            ContentValues v = new ContentValues();
            v.put("nick", nick); v.put("pin", pin); v.put("admin", count == 0 ? 1 : 0);
            d.insert("accounts", null, v);
            ContentValues pv = new ContentValues();
            pv.put("nick", nick); pv.put("gender", ""); pv.put("age", "");
            pv.put("uid", "" + (100000 + Math.abs(nick.hashCode()) % 900000)); pv.put("bio", "");
            d.insertWithOnConflict("profiles", null, pv, SQLiteDatabase.CONFLICT_IGNORE);
            return null;
        }
        String login(String nick, String pin) {
            Cursor c = getReadableDatabase().rawQuery("SELECT pin FROM accounts WHERE nick=?", new String[]{nick});
            if (!c.moveToFirst()) { c.close(); return "这个昵称还没注册"; }
            String saved = c.getString(0); c.close();
            return saved.equals(pin) ? null : "PIN 不对";
        }
        boolean isAdminAccount(String nick) {
            Cursor c = getReadableDatabase().rawQuery("SELECT admin FROM accounts WHERE nick=?", new String[]{nick});
            boolean r = c.moveToFirst() && c.getInt(0) == 1; c.close(); return r;
        }
        List<Post> myPosts(String me, String type) {
            String where = type.equals("fav") ? "faved=1" : type.equals("liked") ? "liked=1" : "author=?";
            String[] args = type.equals("mine") ? new String[]{me} : new String[0];
            List<Post> out = new ArrayList<>();
            Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM posts WHERE pending=0 AND " + where + " ORDER BY id DESC", args);
            while (c.moveToNext()) out.add(read(c)); c.close(); return out;
        }
        int pendingCount() {
            Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM posts WHERE pending=1", null);
            int n = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return n;
        }
        List<Post> pendingPosts() {
            List<Post> out = new ArrayList<>();
            Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM posts WHERE pending=1 ORDER BY id DESC", null);
            while (c.moveToNext()) out.add(read(c)); c.close(); return out;
        }

        void saveAvatar(String nick, String path) {
            avatarPathCache.put(nick, path == null ? "" : path); // v101 同步头像缓存，保存后全站立刻换新头像
            SQLiteDatabase d = getWritableDatabase();
            ContentValues v = new ContentValues(); v.put("avatar", path == null ? "" : path);
            int rows = d.update("profiles", v, "nick=?", new String[]{nick});
            if (rows == 0) {
                v.put("nick", nick); v.put("gender", ""); v.put("age", "");
                v.put("uid", "" + (100000 + Math.abs(nick.hashCode()) % 900000)); v.put("bio", "");
                d.insert("profiles", null, v);
            }
        }
        String sanctionText(String nick) {
            Cursor c = getReadableDatabase().rawQuery("SELECT sanction_type,sanction_until FROM profiles WHERE nick=?", new String[]{nick});
            String type = ""; long until = 0;
            if (c.moveToFirst()) { type = nz(c.getString(0)); until = c.getLong(1); }
            c.close();
            if (type.isEmpty()) return "";
            if (until > 0 && until <= System.currentTimeMillis()) { clearSanction(nick); return ""; }
            return (type.equals("ban") ? "已封号" : "已禁言") + (until < 0 ? "（永久）" : "");
        }
        boolean isSanctioned(String nick) { return !nick.isEmpty() && !sanctionText(nick).isEmpty(); }
        void sanction(String nick, String type, int days) {
            ContentValues v = new ContentValues();
            v.put("sanction_type", type);
            v.put("sanction_until", days < 0 ? -1L : System.currentTimeMillis() + days * 86400000L);
            // 用户管理/举报处理完（禁言/封号）就不再显示：举报计数清零，
            // 之后再被举报满 10 次才会重新进用户管理；想提前恢复走账号申诉到申诉处理
            v.put("report_count", 0); v.put("report_reasons", "");
            SQLiteDatabase d = getWritableDatabase();
            if (d.update("profiles", v, "nick=?", new String[]{nick}) == 0) {
                // 被举报用户可能还没有资料行（示例用户），补一行再处罚，不然处理了没生效
                v.put("nick", nick); v.put("gender", ""); v.put("age", "");
                v.put("uid", "" + (100000 + Math.abs(nick.hashCode()) % 900000)); v.put("bio", "");
                d.insert("profiles", null, v);
            }
        }
        void clearSanction(String nick) {
            ContentValues v = new ContentValues();
            v.put("sanction_type", ""); v.put("sanction_until", 0);
            getWritableDatabase().update("profiles", v, "nick=?", new String[]{nick});
        }
        void reportUser(String peer, String reason, String by) {
            SQLiteDatabase d = getWritableDatabase();
            ContentValues v = new ContentValues();
            v.put("kind", "report"); v.put("title", "被举报用户：" + peer); v.put("author", peer);
            v.put("detail", "举报理由：" + reason + (by.isEmpty() ? "" : "（" + by + " 举报）"));
            v.put("status", "open"); v.put("ts", System.currentTimeMillis());
            d.insert("admin_items", null, v);
            Cursor c = d.rawQuery("SELECT report_reasons FROM profiles WHERE nick=?", new String[]{peer});
            if (c.moveToFirst()) {
                String reasons = nz(c.getString(0));
                if (!reasons.contains(reason)) reasons = reasons.isEmpty() ? reason : reasons + "、" + reason;
                d.execSQL("UPDATE profiles SET report_count=report_count+1, report_reasons=? WHERE nick=?", new Object[]{reasons, peer});
            } else {
                ContentValues pv = new ContentValues();
                pv.put("nick", peer); pv.put("gender", ""); pv.put("age", "");
                pv.put("uid", "" + (100000 + Math.abs(peer.hashCode()) % 900000)); pv.put("bio", "");
                pv.put("report_count", 1); pv.put("report_reasons", reason);
                d.insert("profiles", null, pv);
            }
            c.close();
        }
        List<AdminItem> adminItems(String kind) {
            List<AdminItem> out = new ArrayList<>();
            Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,kind,title,author,detail FROM admin_items WHERE kind=? AND status='open' ORDER BY id DESC",
                new String[]{kind});
            while (c.moveToNext()) {
                AdminItem it = new AdminItem();
                it.id = c.getLong(0); it.kind = c.getString(1); it.title = c.getString(2);
                it.author = c.getString(3); it.detail = c.getString(4);
                out.add(it);
            }
            c.close(); return out;
        }
        void closeAdminItem(long id) {
            getWritableDatabase().execSQL("UPDATE admin_items SET status='closed' WHERE id=?", new Object[]{id});
        }
        List<Post> postsWhere(String where, String[] args) {
            List<Post> out = new ArrayList<>();
            Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM posts WHERE " + where + " ORDER BY id DESC", args);
            while (c.moveToNext()) out.add(read(c));
            c.close(); return out;
        }
        List<Post> appealPosts() { return postsWhere("moderation='appeal'", new String[0]); }
        // 示例申诉卡找对应帖子：先标题+作者精确找，找不到再只按标题找
        Post postByTitleAuthor(String title, String author) {
            if (title == null || title.isEmpty()) return null;
            if (author != null && !author.isEmpty()) {
                List<Post> exact = postsWhere("title=? AND author=?", new String[]{title, author});
                if (!exact.isEmpty()) return exact.get(0);
            }
            List<Post> byTitle = postsWhere("title=?", new String[]{title});
            return byTitle.isEmpty() ? null : byTitle.get(0);
        }
        List<Post> reportPosts() { return postsWhere("moderation='reported' AND pending=0", new String[0]); }
        List<Post> myAppealPosts(String me) { return postsWhere("author=? AND (pending=2 OR moderation='appeal')", new String[]{me}); }
        int myAppealCount(String me) { return myAppealPosts(me).size(); }
        void returnPost(long id) {
            getWritableDatabase().execSQL("UPDATE posts SET pending=2, moderation='returned' WHERE id=?", new Object[]{id});
        }
        void keepReturned(long id) {
            getWritableDatabase().execSQL("UPDATE posts SET pending=2, moderation='returned' WHERE id=?", new Object[]{id});
        }
        void submitAppeal(long id, String reason) {
            getWritableDatabase().execSQL("UPDATE posts SET moderation='appeal', appeal_reason=? WHERE id=?", new Object[]{reason, id});
        }
        // 账号申诉：被禁言/封号的用户在申诉中心申诉，进审核台「申诉处理」，
        // 管理员通过申诉即解除处罚，维持处罚则保持原处罚
        boolean hasOpenSanctionAppeal(String nick) {
            Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM admin_items WHERE kind='appeal' AND status='open' AND author=? AND title LIKE '账号申诉：%'",
                new String[]{nick});
            boolean has = c.moveToFirst(); c.close(); return has;
        }
        void submitSanctionAppeal(String nick, String reason) {
            if (hasOpenSanctionAppeal(nick)) return;
            ContentValues v = new ContentValues();
            v.put("kind", "appeal");
            v.put("title", "账号申诉：" + nick + sanctionText(nick));
            v.put("author", nick);
            v.put("detail", "申诉理由：" + reason);
            v.put("status", "open"); v.put("ts", System.currentTimeMillis());
            getWritableDatabase().insert("admin_items", null, v);
        }
        void resubmitPost(long id) {
            getWritableDatabase().execSQL("UPDATE posts SET pending=1, moderation='' WHERE id=?", new Object[]{id});
        }
        void ignoreReportPost(long id) {
            getWritableDatabase().execSQL("UPDATE posts SET moderation='', report_reason='' WHERE id=?", new Object[]{id});
        }
        void removeReportedPost(long id) {
            getWritableDatabase().execSQL("UPDATE posts SET pending=3, moderation='removed' WHERE id=?", new Object[]{id});
        }
        List<String[]> reportedUsers() {
            // 只显示还没处理的用户：已禁言/封号（处理完）的不显示，包括示例里已处罚的；
            // 处罚到期且计数已被清零的也不会自己冒回来
            List<String[]> out = new ArrayList<>();
            Cursor c = getReadableDatabase().rawQuery(
                "SELECT nick,report_count,report_reasons,sanction_type,sanction_until FROM profiles WHERE report_count>=10"
                    + " AND (sanction_type IS NULL OR sanction_type='' OR (sanction_until>0 AND sanction_until<=?))"
                    + " ORDER BY report_count DESC",
                new String[]{"" + System.currentTimeMillis()});
            while (c.moveToNext()) {
                out.add(new String[]{c.getString(0), "" + c.getInt(1), nz(c.getString(2)), nz(c.getString(3)), "" + c.getLong(4)});
            }
            c.close(); return out;
        }
        int adminCount() {
            int n = pendingCount() + appealPosts().size() + reportPosts().size()
                + adminItems("appeal").size() + adminItems("report").size();
            return n;
        }
        void approve(long id) { getWritableDatabase().execSQL("UPDATE posts SET pending=0, moderation='' WHERE id=?", new Object[]{id}); }
    }
}
