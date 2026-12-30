package com.maimai.library;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Nearby arcade & machine finder powered by nearcade (https://nearca.de / Naptie/nearcade).
 * Supports runtime location permission for city & kilometer-radius nearby lookup, plus shop/machine search.
 */
public class ArcadeActivity extends Activity {

    private static final String BASE = "https://nearca.de";
    private static final int REQ_LOC = 5101;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int[] RADII_KM = {3, 5, 10, 25, 50};

    private static class MachineInfo {
        String name = "";
        String version = "";
        String cost = "";
        String comment = "";
        int quantity = 0;
        int totalAttendance = 0;
    }

    private static class ShopItem {
        int id;
        String name = "";
        String comment = "";
        String regionText = "";
        String cityName = "";
        String detailedAddress = "";
        String hoursText = "";
        boolean hasOpenField;
        boolean isOpen;
        boolean isClosed;
        boolean hasDistance;
        double distanceKm;
        double lat, lng;
        boolean hasCoords;
        String coordSystem = "GCJ02";
        int totalAttendance = 0;
        final List<MachineInfo> games = new ArrayList<>();
    }

    private static class GameTitle {
        final int id;
        final String name;
        GameTitle(int id, String name) { this.id = id; this.name = name; }
    }

    private UiTheme.PageShell shell;
    private LinearLayout nearbyPanel, searchPanel;
    private TextView locInfoTv, locateBtn, statusTv, moreGamesChip;
    private EditText queryEt;
    private ProgressBar loadingBar;
    private ListView listView;
    private ShopAdapter adapter;

    private final int[] tabRef = new int[]{0}; // 0=附近机厅, 1=机厅/机台搜索
    private int selectedRadiusKm = 5;
    private int selectedTitleId = 0; // 0 = 全部机台
    private String selectedTitleName = "全部机台";

    private boolean hasLocation = false;
    private double curLat = 0, curLng = 0;
    private String curCity = "";

    private final List<TextView> radiusChips = new ArrayList<>();
    private final List<TextView> gameChips = new ArrayList<>();
    private final List<Integer> gameChipIds = new ArrayList<>();
    private final List<GameTitle> allGameTitles = new ArrayList<>();

    private final List<ShopItem> nearbyResults = new ArrayList<>();
    private final List<ShopItem> searchResults = new ArrayList<>();
    private int searchTotalCount = 0;

    private final List<LocationListener> activeListeners = new ArrayList<>();
    private Runnable pendingLocTimeout;

    private int dp(float v) { return UiTheme.dp(this, v); }

    @Override public void onBackPressed() {
        if (shell != null && shell.handleBack(this)) return;
        super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        if (shell != null) shell.recreateIfThemeChanged(this);
    }

    @Override protected void onDestroy() {
        stopPendingLocation();
        super.onDestroy();
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        shell = new UiTheme.PageShell(this, "机厅 / 机台查询", "nearcade 音游地图 · 附近机厅与机台状态");

        // Segmented tabs: 附近机厅 | 机厅 / 机台搜索
        final LinearLayout tabRow = new LinearLayout(this);
        UiTheme.buildSegmentedBar(this, tabRow, new String[]{"附近机厅", "机厅 / 机台搜索"}, tabRef,
                new UiTheme.OnSegmentSelected() {
                    public void onSelect(int idx) { onTabChanged(idx); }
                });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(10);
        shell.root.addView(tabRow, tlp);

        // Tab 0 panel: Location city + kilometer radius
        nearbyPanel = new LinearLayout(this);
        nearbyPanel.setOrientation(LinearLayout.VERTICAL);
        nearbyPanel.setBackground(UiTheme.glass(this, 18));
        nearbyPanel.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams nplp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nplp.topMargin = dp(8);

        LinearLayout locRow = new LinearLayout(this);
        locRow.setOrientation(LinearLayout.HORIZONTAL);
        locRow.setGravity(Gravity.CENTER_VERTICAL);

        locInfoTv = new TextView(this);
        locInfoTv.setText("尚未定位，点击右侧授权定位查看附近几公里的机厅");
        locInfoTv.setTextColor(UiTheme.ON_SURFACE);
        locInfoTv.setTextSize(12.5f);
        locInfoTv.setTypeface(Typeface.DEFAULT_BOLD);
        locRow.addView(locInfoTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        locateBtn = UiTheme.makeBtn(this, "重新定位", true);
        locateBtn.setTextSize(11.5f);
        locateBtn.setPadding(dp(11), dp(7), dp(11), dp(7));
        locateBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startLocationFlow(true); }
        });
        LinearLayout.LayoutParams lbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lbp.leftMargin = dp(8);
        locRow.addView(locateBtn, lbp);

        TextView goSearchBtn = UiTheme.makeOutlinedBtn(this, "搜城市");
        goSearchBtn.setTextSize(11.5f);
        goSearchBtn.setPadding(dp(10), dp(7), dp(10), dp(7));
        goSearchBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (tabRow.getChildCount() > 1) tabRow.getChildAt(1).performClick();
                else {
                    tabRef[0] = 1;
                    onTabChanged(1);
                }
                queryEt.requestFocus();
                Toast.makeText(ArcadeActivity.this, "可在上方输入框直接搜索城市或机厅", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams gsbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gsbp.leftMargin = dp(6);
        locRow.addView(goSearchBtn, gsbp);
        nearbyPanel.addView(locRow);

        HorizontalScrollView radScroll = new HorizontalScrollView(this);
        radScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout radRow = new LinearLayout(this);
        radRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < RADII_KM.length; i++) {
            final int km = RADII_KM[i];
            TextView chip = new TextView(this);
            chip.setText("附近 " + km + " km");
            chip.setTextSize(11.5f);
            chip.setPadding(dp(10), dp(5), dp(10), dp(5));
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    selectedRadiusKm = km;
                    updateRadiusChips();
                    if (hasLocation) fetchDiscoverShops();
                    else startLocationFlow(true);
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) clp.leftMargin = dp(6);
            radRow.addView(chip, clp);
            radiusChips.add(chip);
        }
        radScroll.addView(radRow);
        LinearLayout.LayoutParams rslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rslp.topMargin = dp(8);
        nearbyPanel.addView(radScroll, rslp);
        shell.root.addView(nearbyPanel, nplp);
        updateRadiusChips();

        // Tab 1 panel: Keyword search
        searchPanel = new LinearLayout(this);
        searchPanel.setOrientation(LinearLayout.HORIZONTAL);
        searchPanel.setGravity(Gravity.CENTER_VERTICAL);
        searchPanel.setBackground(UiTheme.glass(this, 18));
        searchPanel.setPadding(dp(10), dp(8), dp(10), dp(8));
        searchPanel.setVisibility(View.GONE);
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        splp.topMargin = dp(8);

        queryEt = new EditText(this);
        queryEt.setHint("输入城市、区县、商场或机厅名称");
        queryEt.setHintTextColor(UiTheme.ON_SURFACE_VARIANT);
        queryEt.setTextColor(UiTheme.ON_SURFACE);
        queryEt.setTextSize(13.5f);
        queryEt.setSingleLine(true);
        queryEt.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        queryEt.setBackground(UiTheme.round(this, UiTheme.SURFACE, 12, UiTheme.OUTLINE_VARIANT));
        queryEt.setPadding(dp(12), dp(8), dp(12), dp(8));
        queryEt.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    performSearch();
                    return true;
                }
                return false;
            }
        });
        searchPanel.addView(queryEt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView searchBtn = UiTheme.makeBtn(this, "搜索", true);
        searchBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        searchBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { performSearch(); }
        });
        LinearLayout.LayoutParams sbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbp.leftMargin = dp(8);
        searchPanel.addView(searchBtn, sbp);
        shell.root.addView(searchPanel, splp);

        // Machine / Game Title Filter Strip
        HorizontalScrollView gameScroll = new HorizontalScrollView(this);
        gameScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout gameRow = new LinearLayout(this);
        gameRow.setOrientation(LinearLayout.HORIZONTAL);
        int[] presetIds = {0, 1, 3, 4, 15};
        String[] presetNames = {"全部机台", "舞萌DX", "中二节奏", "音律炫动", "太鼓达人"};
        for (int i = 0; i < presetIds.length; i++) {
            final int gid = presetIds[i];
            final String gname = presetNames[i];
            TextView chip = new TextView(this);
            chip.setText(gname);
            chip.setTextSize(11.5f);
            chip.setPadding(dp(10), dp(5), dp(10), dp(5));
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { selectGameFilter(gid, gname); }
            });
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) glp.leftMargin = dp(6);
            gameRow.addView(chip, glp);
            gameChips.add(chip);
            gameChipIds.add(gid);
        }
        moreGamesChip = new TextView(this);
        moreGamesChip.setText("更多机台 ▾");
        moreGamesChip.setTextSize(11.5f);
        moreGamesChip.setPadding(dp(10), dp(5), dp(10), dp(5));
        moreGamesChip.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showAllGamesDialog(); }
        });
        LinearLayout.LayoutParams mglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mglp.leftMargin = dp(6);
        gameRow.addView(moreGamesChip, mglp);
        gameScroll.addView(gameRow);
        LinearLayout.LayoutParams gslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gslp.topMargin = dp(8);
        shell.root.addView(gameScroll, gslp);
        updateGameChips();

        // Status row
        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(6);
        mlp.bottomMargin = dp(4);

        loadingBar = new ProgressBar(this);
        loadingBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(dp(18), dp(18));
        pblp.rightMargin = dp(6);
        metaRow.addView(loadingBar, pblp);

        statusTv = new TextView(this);
        statusTv.setText("准备定位附近机厅...");
        statusTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        statusTv.setTextSize(12f);
        metaRow.addView(statusTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        shell.root.addView(metaRow, mlp);

        listView = new ListView(this);
        listView.setVerticalScrollBarEnabled(false);
        shell.setOnTitleDoubleTap(new Runnable() {
            public void run() { if (listView != null) listView.smoothScrollToPosition(0); }
        });
        listView.setDivider(null);
        listView.setDividerHeight(dp(8));
        listView.setClipToPadding(false);
        listView.setPadding(0, 0, 0, dp(16));
        adapter = new ShopAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                List<ShopItem> cur = currentList();
                if (pos >= 0 && pos < cur.size()) showShopDetail(cur.get(pos));
            }
        });
        shell.root.addView(listView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(shell.frame);
        loadGameTitlesAsync();
        startLocationFlow(true);
    }

    private void onTabChanged(int idx) {
        nearbyPanel.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        searchPanel.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        refreshListDisplay();
    }

    private List<ShopItem> currentList() {
        return tabRef[0] == 0 ? nearbyResults : searchResults;
    }

    private void refreshListDisplay() {
        adapter.notifyDataSetChanged();
        if (tabRef[0] == 0) {
            if (hasLocation) {
                String cityPrefix = curCity.isEmpty() ? "" : (curCity + " · ");
                statusTv.setText(cityPrefix + "附近 " + selectedRadiusKm + " km 内共 " + nearbyResults.size() + " 家机厅");
            } else {
                statusTv.setText("请允许定位权限以查看附近机厅，或切换至「机厅 / 机台搜索」");
            }
        } else {
            String extraTotal = searchTotalCount > searchResults.size()
                    ? ("（共匹配 " + searchTotalCount + " 家，显示前 " + searchResults.size() + " 家）")
                    : ("（" + selectedTitleName + "）");
            statusTv.setText("搜索结果：" + searchResults.size() + " 家机厅" + extraTotal);
        }
    }

    private void updateRadiusChips() {
        for (int i = 0; i < radiusChips.size(); i++) {
            boolean sel = RADII_KM[i] == selectedRadiusKm;
            TextView tv = radiusChips.get(i);
            tv.setBackground(UiTheme.chipBg(this, sel));
            tv.setTextColor(sel ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
            tv.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    private void selectGameFilter(int id, String name) {
        selectedTitleId = id;
        selectedTitleName = name;
        updateGameChips();
        if (tabRef[0] == 0) {
            if (hasLocation) fetchDiscoverShops();
        } else {
            if (!queryEt.getText().toString().trim().isEmpty()) performSearch();
        }
    }

    private void updateGameChips() {
        boolean matchedPreset = false;
        for (int i = 0; i < gameChips.size(); i++) {
            boolean sel = gameChipIds.get(i) == selectedTitleId;
            if (sel) matchedPreset = true;
            TextView tv = gameChips.get(i);
            tv.setBackground(UiTheme.chipBg(this, sel));
            tv.setTextColor(sel ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
            tv.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        boolean customSel = selectedTitleId > 0 && !matchedPreset;
        moreGamesChip.setText(customSel ? (selectedTitleName + " ▾") : "更多机台 ▾");
        moreGamesChip.setBackground(UiTheme.chipBg(this, customSel));
        moreGamesChip.setTextColor(customSel ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
        moreGamesChip.setTypeface(customSel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private void loadGameTitlesAsync() {
        new Thread(new Runnable() {
            public void run() {
                try {
                    String raw = httpGet(BASE + "/api/game-titles");
                    JSONObject obj = new JSONObject(raw);
                    JSONArray arr = obj.optJSONArray("titles");
                    if (arr != null) {
                        final List<GameTitle> list = new ArrayList<>();
                        list.add(new GameTitle(0, "全部机台"));
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject g = arr.optJSONObject(i);
                            if (g == null) continue;
                            list.add(new GameTitle(g.optInt("id", 0), g.optString("name", "")));
                        }
                        MAIN.post(new Runnable() {
                            public void run() {
                                allGameTitles.clear();
                                allGameTitles.addAll(list);
                            }
                        });
                    }
                } catch (Exception ignore) {}
            }
        }).start();
    }

    private void showAllGamesDialog() {
        if (allGameTitles.isEmpty()) {
            Toast.makeText(this, "机台列表正在加载中，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);
        final android.app.Dialog[] ref = new android.app.Dialog[1];
        for (int i = 0; i < allGameTitles.size(); i++) {
            final GameTitle gt = allGameTitles.get(i);
            boolean sel = gt.id == selectedTitleId;
            TextView row = new TextView(this);
            row.setText((sel ? "✓  " : "    ") + gt.name);
            row.setTextColor(sel ? UiTheme.PRIMARY : UiTheme.ON_SURFACE);
            row.setTextSize(13.5f);
            row.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            if (sel) row.setBackground(UiTheme.primaryContainerBg(this, 10));
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (ref[0] != null) ref[0].dismiss();
                    selectGameFilter(gt.id, gt.name);
                }
            });
            listCol.addView(row);
            if (i != allGameTitles.size() - 1) {
                View sep = new View(this);
                sep.setBackgroundColor(UiTheme.DIVIDER);
                listCol.addView(sep, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
            }
        }
        ref[0] = UiTheme.showGlassDialog(this, "选择筛选机台类型", listCol, "关闭", null, null);
    }

    // ---------- Runtime Location Permission & Coordinates ----------

    private boolean hasLocationPerm() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void startLocationFlow(boolean askIfMissing) {
        if (!hasLocationPerm()) {
            if (askIfMissing && Build.VERSION.SDK_INT >= 23) {
                locInfoTv.setText("正在请求定位权限以获取当前城市与附近机厅...");
                requestPermissions(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                }, REQ_LOC);
            } else {
                locInfoTv.setText("未授予定位权限（可点「重新定位」或切换「机厅/机台搜索」）");
                refreshListDisplay();
            }
            return;
        }
        obtainDeviceLocation();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOC) {
            boolean granted = false;
            if (grantResults != null) {
                for (int r : grantResults) {
                    if (r == PackageManager.PERMISSION_GRANTED) { granted = true; break; }
                }
            }
            if (granted) {
                obtainDeviceLocation();
            } else {
                boolean permBlocked = Build.VERSION.SDK_INT >= 23
                        && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
                        && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION);
                locInfoTv.setText(permBlocked
                        ? "定位权限已被拒绝且不再提示，可到系统设置开启或点右侧「搜城市」"
                        : "定位权限被拒绝，可点「重新定位」或右侧「搜城市」");
                statusTv.setText("未获得定位权限，可切换至「机厅 / 机台搜索」按城市查找");
                Toast.makeText(this,
                        permBlocked ? "请在系统应用权限中开启位置信息，或直接点「搜城市」查找" : "未授予定位权限，您仍可在右侧按城市/机厅名称搜索",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void obtainDeviceLocation() {
        stopPendingLocation();
        final LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            locInfoTv.setText("当前设备不支持定位服务");
            return;
        }
        loadingBar.setVisibility(View.VISIBLE);
        locInfoTv.setText("正在获取当前定位...");

        Location best = null;
        try {
            for (String prov : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
                if (!lm.isProviderEnabled(prov)) continue;
                Location l = lm.getLastKnownLocation(prov);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
        } catch (SecurityException ignore) {}

        long ageMs = best != null ? Math.abs(System.currentTimeMillis() - best.getTime()) : Long.MAX_VALUE;
        if (best != null && ageMs < 15 * 60 * 1000L) {
            onLocationResolved(best);
            return;
        }

        final Location fallbackBest = best;
        List<String> providers = new ArrayList<>();
        try {
            if (Build.VERSION.SDK_INT >= 31 && lm.isProviderEnabled("fused")) providers.add("fused");
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) providers.add(LocationManager.NETWORK_PROVIDER);
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) providers.add(LocationManager.GPS_PROVIDER);
        } catch (Exception ignore) {}

        if (providers.isEmpty()) {
            loadingBar.setVisibility(View.GONE);
            if (fallbackBest != null) {
                onLocationResolved(fallbackBest);
            } else {
                locInfoTv.setText("系统定位开关未打开，请打开定位或点右侧「搜城市」");
                statusTv.setText("请在系统设置开启定位服务");
            }
            return;
        }

        pendingLocTimeout = new Runnable() {
            public void run() {
                stopPendingLocation();
                if (fallbackBest != null) {
                    onLocationResolved(fallbackBest);
                } else {
                    loadingBar.setVisibility(View.GONE);
                    locInfoTv.setText("定位超时，请稍后重试或点右侧「搜城市」");
                    statusTv.setText("定位超时，可切换至「机厅 / 机台搜索」");
                }
            }
        };
        MAIN.postDelayed(pendingLocTimeout, 8000L);
        boolean registeredAny = false;
        for (String p : providers) {
            try {
                LocationListener ll = new LocationListener() {
                    public void onLocationChanged(Location location) {
                        stopPendingLocation();
                        onLocationResolved(location);
                    }
                    public void onStatusChanged(String pr, int s, Bundle e) {}
                    public void onProviderEnabled(String pr) {}
                    public void onProviderDisabled(String pr) {}
                };
                activeListeners.add(ll);
                lm.requestSingleUpdate(p, ll, Looper.getMainLooper());
                registeredAny = true;
            } catch (Exception ignore) {}
        }
        if (!registeredAny) {
            stopPendingLocation();
            loadingBar.setVisibility(View.GONE);
            if (fallbackBest != null) onLocationResolved(fallbackBest);
            else locInfoTv.setText("定位启动失败，可使用「搜城市」手动查找");
        }
    }

    private void stopPendingLocation() {
        if (pendingLocTimeout != null) {
            MAIN.removeCallbacks(pendingLocTimeout);
            pendingLocTimeout = null;
        }
        if (!activeListeners.isEmpty()) {
            try {
                LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
                if (lm != null) {
                    for (LocationListener ll : activeListeners) lm.removeUpdates(ll);
                }
            } catch (Exception ignore) {}
            activeListeners.clear();
        }
    }

    private void onLocationResolved(Location loc) {
        if (loc == null) return;
        double[] gcj = wgs84ToGcj02(loc.getLatitude(), loc.getLongitude());
        curLat = gcj[0];
        curLng = gcj[1];
        hasLocation = true;
        locInfoTv.setText(String.format(Locale.US, "已定位 (%.4f, %.4f) · 正在解析城市...", curLat, curLng));
        resolveCityNameAsync(loc.getLatitude(), loc.getLongitude());
        fetchDiscoverShops();
    }

    private void resolveCityNameAsync(final double lat, final double lng) {
        new Thread(new Runnable() {
            public void run() {
                String city = "";
                try {
                    if (Geocoder.isPresent()) {
                        Geocoder gc = new Geocoder(ArcadeActivity.this, Locale.CHINA);
                        List<Address> addrs = gc.getFromLocation(lat, lng, 1);
                        if (addrs != null && !addrs.isEmpty()) {
                            Address a = addrs.get(0);
                            String locName = a.getLocality();
                            String admin = a.getAdminArea();
                            String sub = a.getSubLocality();
                            if (locName != null && !locName.isEmpty()) {
                                city = locName + (sub != null && !sub.isEmpty() && !sub.equals(locName) ? " " + sub : "");
                            } else if (admin != null && !admin.isEmpty()) {
                                city = admin + (sub != null && !sub.isEmpty() ? " " + sub : "");
                            }
                        }
                    }
                } catch (Exception ignore) {}
                final String found = city;
                if (!found.isEmpty()) {
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            curCity = found;
                            locInfoTv.setText("当前定位城市：" + curCity);
                            refreshListDisplay();
                        }
                    });
                }
            }
        }).start();
    }

    // ---------- nearcade API Calls ----------

    private void fetchDiscoverShops() {
        if (!hasLocation) return;
        loadingBar.setVisibility(View.VISIBLE);
        statusTv.setText("正在搜索附近 " + selectedRadiusKm + " km 机厅...");
        final double qLat = curLat, qLng = curLng;
        final int rad = selectedRadiusKm;
        final int tid = selectedTitleId;

        new Thread(new Runnable() {
            public void run() {
                try {
                    StringBuilder ub = new StringBuilder(BASE)
                            .append("/api/discover?latitude=").append(qLat)
                            .append("&longitude=").append(qLng)
                            .append("&radius=").append(rad)
                            .append("&limit=50");
                    if (tid > 0) ub.append("&titleIds=").append(tid);
                    String raw = httpGet(ub.toString());
                    JSONObject root = new JSONObject(raw);
                    final List<ShopItem> parsed = parseShopArray(root.optJSONArray("shops"));

                    MAIN.post(new Runnable() {
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            loadingBar.setVisibility(View.GONE);
                            nearbyResults.clear();
                            nearbyResults.addAll(parsed);
                            if (curCity.isEmpty() && !parsed.isEmpty() && !parsed.get(0).cityName.isEmpty()) {
                                curCity = parsed.get(0).cityName;
                                locInfoTv.setText("当前所在城市：" + curCity);
                            } else if (curCity.isEmpty()) {
                                locInfoTv.setText(String.format(Locale.US, "已定位 (%.4f, %.4f)", qLat, qLng));
                            }
                            refreshListDisplay();
                        }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            loadingBar.setVisibility(View.GONE);
                            statusTv.setText("获取附近机厅失败：" + e.getMessage());
                            Toast.makeText(ArcadeActivity.this, "查询失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void performSearch() {
        final String q = queryEt.getText().toString().trim();
        if (q.isEmpty() && selectedTitleId <= 0) {
            Toast.makeText(this, "请输入城市/机厅关键字或选择机台类型", Toast.LENGTH_SHORT).show();
            return;
        }
        loadingBar.setVisibility(View.VISIBLE);
        statusTv.setText("正在搜索 nearcade 机厅...");
        final int tid = selectedTitleId;

        new Thread(new Runnable() {
            public void run() {
                try {
                    StringBuilder ub = new StringBuilder(BASE).append("/api/shops?limit=40&page=1");
                    if (!q.isEmpty()) ub.append("&q=").append(URLEncoder.encode(q, "UTF-8"));
                    if (tid > 0) ub.append("&titleIds=").append(tid);
                    String raw = httpGet(ub.toString());
                    JSONObject root = new JSONObject(raw);
                    final int totalCnt = root.optInt("totalCount", 0);
                    final List<ShopItem> parsed = parseShopArray(root.optJSONArray("shops"));

                    MAIN.post(new Runnable() {
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            loadingBar.setVisibility(View.GONE);
                            searchResults.clear();
                            searchResults.addAll(parsed);
                            searchTotalCount = totalCnt;
                            refreshListDisplay();
                        }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            loadingBar.setVisibility(View.GONE);
                            statusTv.setText("搜索失败：" + e.getMessage());
                            Toast.makeText(ArcadeActivity.this, "搜索失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void showShopDetail(final ShopItem item) {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView addrTv = new TextView(this);
        String fullAddr = (item.regionText.isEmpty() ? "" : item.regionText + "\n") + item.detailedAddress;
        addrTv.setText("地址：" + (fullAddr.trim().isEmpty() ? "-" : fullAddr.trim()));
        addrTv.setTextColor(UiTheme.ON_SURFACE);
        addrTv.setTextSize(13f);
        box.addView(addrTv);

        if (!item.hoursText.isEmpty() || item.hasOpenField || item.hasDistance) {
            TextView metaTv = new TextView(this);
            StringBuilder msb = new StringBuilder();
            if (item.hasOpenField) msb.append(item.isOpen ? "当前营业中" : "当前已打烊");
            if (!item.hoursText.isEmpty()) {
                if (msb.length() > 0) msb.append(" · ");
                msb.append("营业时间：").append(item.hoursText);
            }
            if (item.hasDistance) {
                if (msb.length() > 0) msb.append("\n");
                msb.append(String.format(Locale.US, "距离当前位置：%.2f km", item.distanceKm));
            }
            if (item.totalAttendance > 0) {
                if (msb.length() > 0) msb.append(" · ");
                msb.append("在勤人数：").append(item.totalAttendance);
            }
            metaTv.setText(msb.toString());
            metaTv.setTextColor(UiTheme.PRIMARY);
            metaTv.setTextSize(12.5f);
            metaTv.setPadding(0, dp(6), 0, 0);
            box.addView(metaTv);
        }

        if (!item.comment.isEmpty()) {
            TextView cmtTv = new TextView(this);
            cmtTv.setText(item.comment);
            cmtTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
            cmtTv.setTextSize(12f);
            cmtTv.setBackground(UiTheme.round(this, UiTheme.SURFACE_HIGH, 12, UiTheme.OUTLINE_VARIANT));
            cmtTv.setPadding(dp(10), dp(8), dp(10), dp(8));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.topMargin = dp(8);
            box.addView(cmtTv, clp);
        }

        TextView cabHdr = new TextView(this);
        cabHdr.setText("机台列表与机况（" + item.games.size() + "）");
        cabHdr.setTextColor(UiTheme.PRIMARY);
        cabHdr.setTextSize(13.5f);
        cabHdr.setTypeface(Typeface.DEFAULT_BOLD);
        cabHdr.setPadding(0, dp(12), 0, dp(6));
        box.addView(cabHdr);

        for (MachineInfo gm : item.games) {
            LinearLayout mc = new LinearLayout(this);
            mc.setOrientation(LinearLayout.VERTICAL);
            mc.setBackground(UiTheme.glass(this, 12));
            mc.setPadding(dp(10), dp(8), dp(10), dp(8));
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.bottomMargin = dp(6);

            StringBuilder titleLine = new StringBuilder(gm.name);
            if (!gm.version.isEmpty()) titleLine.append(" · ").append(gm.version);
            if (gm.quantity > 0) titleLine.append(" ×").append(gm.quantity);
            if (!gm.cost.isEmpty()) titleLine.append("（").append(gm.cost).append("）");
            if (gm.totalAttendance > 0) titleLine.append(" · 在勤 ").append(gm.totalAttendance);

            TextView mt = new TextView(this);
            mt.setText(titleLine.toString());
            mt.setTextColor(UiTheme.ON_SURFACE);
            mt.setTextSize(12.5f);
            mt.setTypeface(Typeface.DEFAULT_BOLD);
            mc.addView(mt);

            if (!gm.comment.isEmpty()) {
                TextView gc = new TextView(this);
                gc.setText(gm.comment);
                gc.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                gc.setTextSize(11.5f);
                gc.setPadding(0, dp(3), 0, 0);
                mc.addView(gc);
            }
            box.addView(mc, mlp);
        }

        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(8);

        TextView copyBtn = UiTheme.makeOutlinedBtn(this, "复制地址");
        copyBtn.setTextSize(12f);
        copyBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        copyBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("address", item.detailedAddress));
                Toast.makeText(ArcadeActivity.this, "已复制地址", Toast.LENGTH_SHORT).show();
            }
        });
        actRow.addView(copyBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (item.hasCoords) {
            TextView navBtn = UiTheme.makeOutlinedBtn(this, "地图导航");
            navBtn.setTextSize(12f);
            navBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
            navBtn.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    try {
                        Uri geo = Uri.parse(String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)",
                                item.lat, item.lng, item.lat, item.lng, Uri.encode(item.name)));
                        startActivity(new Intent(Intent.ACTION_VIEW, geo));
                    } catch (Exception e) {
                        Toast.makeText(ArcadeActivity.this, "未找到地图应用", Toast.LENGTH_SHORT).show();
                    }
                }
            });
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nlp.leftMargin = dp(6);
            actRow.addView(navBtn, nlp);
        }

        TextView webBtn = UiTheme.makeBtn(this, "详情网页 ↗", true);
        webBtn.setTextSize(12f);
        webBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        webBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(BASE + "/shops/" + item.id)));
                } catch (Exception ignore) {}
            }
        });
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wlp.leftMargin = dp(6);
        actRow.addView(webBtn, wlp);
        box.addView(actRow, alp);

        UiTheme.showGlassDialog(this, item.name, box, "关闭", null, null);
    }

    // ---------- JSON Parsing & Geometry ----------

    private static List<ShopItem> parseShopArray(JSONArray arr) {
        List<ShopItem> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            ShopItem s = new ShopItem();
            s.id = o.optInt("id", 0);
            s.name = o.optString("name", "");
            s.comment = o.optString("comment", "").trim();
            if ("null".equals(s.comment)) s.comment = "";

            JSONObject addr = o.optJSONObject("address");
            if (addr != null) {
                s.detailedAddress = addr.optString("detailed", "");
                JSONArray reg = addr.optJSONArray("region");
                if (reg != null && reg.length() > 0) {
                    StringBuilder rb = new StringBuilder();
                    for (int r = 0; r < reg.length(); r++) {
                        JSONObject ro = reg.optJSONObject(r);
                        String rn = ro != null ? ro.optString("name", "") : "";
                        if ("中国".equals(rn) || "China".equalsIgnoreCase(rn)) continue;
                        if (!rn.isEmpty()) {
                            if (rb.length() > 0) rb.append(" · ");
                            rb.append(rn);
                            if (r == 1 || (s.cityName.isEmpty() && r == 0)) s.cityName = rn;
                        }
                    }
                    s.regionText = rb.toString();
                } else {
                    JSONArray gen = addr.optJSONArray("general");
                    if (gen != null) {
                        StringBuilder rb = new StringBuilder();
                        for (int r = 0; r < gen.length(); r++) {
                            String gn = gen.optString(r, "");
                            if ("中国".equals(gn) || "China".equalsIgnoreCase(gn)) continue;
                            if (!gn.isEmpty()) {
                                if (rb.length() > 0) rb.append(" · ");
                                rb.append(gn);
                                if (s.cityName.isEmpty()) s.cityName = gn;
                            }
                        }
                        s.regionText = rb.toString();
                    }
                }
            }

            JSONArray hours = o.optJSONArray("openingHours");
            if (hours != null && hours.length() > 0) {
                JSONArray seg = hours.optJSONArray(0);
                if (seg != null && seg.length() >= 2) {
                    JSONObject h0 = seg.optJSONObject(0);
                    JSONObject h1 = seg.optJSONObject(1);
                    if (h0 != null && h1 != null) {
                        s.hoursText = String.format(Locale.US, "%02d:%02d - %02d:%02d",
                                h0.optInt("hour"), h0.optInt("minute"),
                                h1.optInt("hour"), h1.optInt("minute"));
                    }
                }
            }

            if (o.has("isOpen") && !o.isNull("isOpen")) {
                s.hasOpenField = true;
                s.isOpen = o.optBoolean("isOpen", false);
            }
            s.isClosed = o.optBoolean("isClosed", false);
            if (o.has("distance") && !o.isNull("distance")) {
                s.hasDistance = true;
                s.distanceKm = o.optDouble("distance", 0);
            }
            s.totalAttendance = o.optInt("totalAttendance", 0);

            JSONObject loc = o.optJSONObject("location");
            if (loc != null) {
                JSONArray coords = loc.optJSONArray("coordinates");
                if (coords != null && coords.length() >= 2) {
                    s.lng = coords.optDouble(0, 0);
                    s.lat = coords.optDouble(1, 0);
                    s.hasCoords = (s.lat != 0 || s.lng != 0);
                }
                s.coordSystem = loc.optString("coordinateSystem", "GCJ02");
            }

            JSONArray games = o.optJSONArray("games");
            if (games != null) {
                for (int g = 0; g < games.length(); g++) {
                    JSONObject go = games.optJSONObject(g);
                    if (go == null) continue;
                    MachineInfo gm = new MachineInfo();
                    gm.name = go.optString("name", "");
                    gm.version = go.optString("version", "");
                    gm.cost = go.optString("cost", "");
                    gm.comment = go.optString("comment", "").trim();
                    if ("null".equals(gm.comment)) gm.comment = "";
                    gm.quantity = go.optInt("quantity", 0);
                    gm.totalAttendance = go.optInt("totalAttendance", 0);
                    s.games.add(gm);
                }
            }
            out.add(s);
        }
        return out;
    }

    // Standard WGS84 -> GCJ02 conversion inside China so GPS distance aligns with nearcade GCJ02 points
    private static double[] wgs84ToGcj02(double lat, double lng) {
        if (lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271) {
            return new double[]{lat, lng};
        }
        double a = 6378245.0;
        double ee = 0.00669342162296594323;
        double dLat = transformLat(lng - 105.0, lat - 35.0);
        double dLng = transformLng(lng - 105.0, lat - 35.0);
        double radLat = lat / 180.0 * Math.PI;
        double magic = Math.sin(radLat);
        magic = 1 - ee * magic * magic;
        double sqrtMagic = Math.sqrt(magic);
        dLat = (dLat * 180.0) / ((a * (1 - ee)) / (magic * sqrtMagic) * Math.PI);
        dLng = (dLng * 180.0) / (a / sqrtMagic * Math.cos(radLat) * Math.PI);
        return new double[]{lat + dLat, lng + dLng};
    }

    private static double transformLat(double x, double y) {
        double ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
        return ret;
    }

    private static double transformLng(double x, double y) {
        double ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
        return ret;
    }

    // ---------- Adapter ----------

    private static class ShopHolder {
        TextView title, dist, openTag, sub, machines;
    }

    private class ShopAdapter extends BaseAdapter {
        public int getCount() { return currentList().size(); }
        public Object getItem(int pos) { return currentList().get(pos); }
        public long getItemId(int pos) { return pos; }

        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout card;
            ShopHolder h;
            if (convert == null) {
                card = new LinearLayout(ArcadeActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(UiTheme.glass(ArcadeActivity.this, 16));
                card.setElevation(dp(1.5f));
                card.setPadding(dp(12), dp(10), dp(12), dp(10));

                h = new ShopHolder();

                LinearLayout top = new LinearLayout(ArcadeActivity.this);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);

                h.title = new TextView(ArcadeActivity.this);
                h.title.setTextColor(UiTheme.ON_SURFACE);
                h.title.setTextSize(14.5f);
                h.title.setTypeface(Typeface.DEFAULT_BOLD);
                h.title.setMaxLines(2);
                h.title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                top.addView(h.title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                h.dist = new TextView(ArcadeActivity.this);
                h.dist.setTextSize(11f);
                h.dist.setTypeface(Typeface.DEFAULT_BOLD);
                h.dist.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
                h.dist.setBackground(UiTheme.primaryContainerBg(ArcadeActivity.this, 8));
                h.dist.setPadding(dp(7), dp(2), dp(7), dp(2));
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.leftMargin = dp(6);
                top.addView(h.dist, dlp);

                h.openTag = new TextView(ArcadeActivity.this);
                h.openTag.setTextSize(10.5f);
                h.openTag.setTypeface(Typeface.DEFAULT_BOLD);
                h.openTag.setPadding(dp(7), dp(2), dp(7), dp(2));
                LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                olp.leftMargin = dp(6);
                top.addView(h.openTag, olp);
                card.addView(top);

                h.sub = new TextView(ArcadeActivity.this);
                h.sub.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                h.sub.setTextSize(12f);
                h.sub.setPadding(0, dp(4), 0, 0);
                card.addView(h.sub);

                h.machines = new TextView(ArcadeActivity.this);
                h.machines.setTextColor(UiTheme.PRIMARY);
                h.machines.setTextSize(11.5f);
                h.machines.setPadding(0, dp(4), 0, 0);
                card.addView(h.machines);

                card.setTag(h);
            } else {
                card = (LinearLayout) convert;
                h = (ShopHolder) card.getTag();
            }

            ShopItem item = currentList().get(pos);
            h.title.setText(item.name);

            if (item.hasDistance) {
                h.dist.setVisibility(View.VISIBLE);
                h.dist.setText(item.distanceKm < 1.0
                        ? Math.round(item.distanceKm * 1000) + " m"
                        : String.format(Locale.US, "%.2f km", item.distanceKm));
            } else {
                h.dist.setVisibility(View.GONE);
            }

            if (item.isClosed) {
                h.openTag.setVisibility(View.VISIBLE);
                h.openTag.setText("已停业");
                h.openTag.setTextColor(0xFF9C1C1C);
                h.openTag.setBackground(UiTheme.round(ArcadeActivity.this, 0xFFFFE4E4, 8, 0));
            } else if (item.hasOpenField) {
                h.openTag.setVisibility(View.VISIBLE);
                h.openTag.setText(item.isOpen ? "营业中" : "已打烊");
                h.openTag.setTextColor(item.isOpen ? 0xFF13522B : UiTheme.ON_SURFACE_VARIANT);
                h.openTag.setBackground(UiTheme.round(ArcadeActivity.this,
                        item.isOpen ? 0xFFD9F7E4 : UiTheme.SURFACE_HIGH, 8, 0));
            } else {
                h.openTag.setVisibility(View.GONE);
            }

            String addrText = (item.regionText.isEmpty() ? "" : item.regionText + " · ") + item.detailedAddress;
            h.sub.setText(addrText.trim());

            if (!item.games.isEmpty()) {
                StringBuilder mb = new StringBuilder();
                int shown = Math.min(4, item.games.size());
                for (int i = 0; i < shown; i++) {
                    MachineInfo gm = item.games.get(i);
                    if (i > 0) mb.append(" · ");
                    mb.append(gm.name);
                    if (gm.quantity > 0) mb.append("×").append(gm.quantity);
                }
                if (item.games.size() > shown) mb.append(" 等").append(item.games.size()).append("种机台");
                h.machines.setVisibility(View.VISIBLE);
                h.machines.setText(mb.toString());
            } else {
                h.machines.setVisibility(View.GONE);
            }

            return card;
        }
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", "maimai-library/" + MainActivity.VERSION_NAME);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        try {
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(32768);
            byte[] buf = new byte[16384];
            int n;
            while (is != null && (n = is.read(buf)) > 0) bo.write(buf, 0, n);
            if (code >= 400) throw new Exception("HTTP " + code);
            return bo.toString("UTF-8");
        } finally {
            conn.disconnect();
        }
    }
}
