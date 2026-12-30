package com.maimai.library;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Diving-Fish player score record model + sprite/color helpers. */
public class ProberRecord {
    public double achievements;
    public double ds;
    public int dxScore;
    public String fc = "";
    public String fs = "";
    public String level = "";
    public int levelIndex;
    public String levelLabel = "";
    public int ra;
    public String rate = "";
    public int songId;
    public String title = "";
    public String type = "";

    public static List<ProberRecord> parseArray(JSONArray arr) {
        List<ProberRecord> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            ProberRecord r = new ProberRecord();
            r.achievements = o.optDouble("achievements", 0);
            r.ds = o.optDouble("ds", 0);
            r.dxScore = o.optInt("dxScore", o.optInt("dx_score", 0));
            r.fc = cleanNullStr(o.optString("fc", ""));
            r.fs = cleanNullStr(o.optString("fs", ""));
            r.level = cleanNullStr(o.optString("level", ""));
            r.levelIndex = o.optInt("level_index", 0);
            r.levelLabel = cleanNullStr(o.optString("level_label", ""));
            r.ra = o.optInt("ra", 0);
            r.rate = cleanNullStr(o.optString("rate", ""));
            r.songId = o.optInt("song_id", 0);
            r.title = cleanNullStr(o.optString("title", ""));
            r.type = cleanNullStr(o.optString("type", ""));
            out.add(r);
        }
        return out;
    }

    private static String cleanNullStr(String s) {
        if (s == null || "null".equals(s)) return "";
        return s.trim();
    }

    public boolean isAp() {
        return "ap".equalsIgnoreCase(fc) || "app".equalsIgnoreCase(fc);
    }

    public int computedRating() {
        if (ds <= 0 && ra > 0) return ra;
        int base = RatingCalc.achievementToRating(
                (int) Math.round(ds * 10.0),
                (int) Math.round(achievements * 10000.0));
        return base + (isAp() && base > 0 ? 1 : 0);
    }

    public int getMainColor() {
        switch (levelIndex) {
            case 0: return 0xFF6FE163;
            case 1: return 0xFFF8DF3B;
            case 2: return 0xFFFF818D;
            case 3: return 0xFFC27FF4;
            default: return 0xFFE5DDEA;
        }
    }

    public int getShadowColor() {
        switch (levelIndex) {
            case 0: return 0xFF025235;
            case 1: return 0xFFC7450C;
            case 2: return 0xFFC02138;
            case 3: return 0xFF671B8D;
            default: return 0xFF8C2DD5;
        }
    }

    public String getFcAsset() {
        switch (fc) {
            case "fc": return "prober/mmd_player_rtsong_fc.png";
            case "fcp": return "prober/mmd_player_rtsong_fcp.png";
            case "ap": return "prober/mmd_player_rtsong_ap.png";
            case "app": return "prober/mmd_player_rtsong_app.png";
            default: return "prober/mmd_player_rtsong_stub.png";
        }
    }

    public String getFsAsset() {
        switch (fs) {
            case "fs": return "prober/mmd_player_rtsong_fs.png";
            case "fsp": return "prober/mmd_player_rtsong_fsp.png";
            case "fsd": return "prober/mmd_player_rtsong_fsd.png";
            case "fsdp": return "prober/mmd_player_rtsong_fsdp.png";
            default: return "prober/mmd_player_rtsong_stub.png";
        }
    }

    public String getRankAsset() {
        String r = rate == null ? "" : rate.toLowerCase(java.util.Locale.ROOT).trim().replace("+", "p");
        switch (r) {
            case "d": case "c": case "b": case "bb": case "bbb":
            case "a": case "aa": case "aaa":
            case "s": case "sp": case "ss": case "ssp": case "sss": case "sssp":
                return "prober/mmd_player_rtsong_" + r + ".png";
            default:
                if (achievements >= 100.5) return "prober/mmd_player_rtsong_sssp.png";
                if (achievements >= 100.0) return "prober/mmd_player_rtsong_sss.png";
                if (achievements >= 99.5) return "prober/mmd_player_rtsong_ssp.png";
                if (achievements >= 99.0) return "prober/mmd_player_rtsong_ss.png";
                if (achievements >= 98.0) return "prober/mmd_player_rtsong_sp.png";
                if (achievements >= 97.0) return "prober/mmd_player_rtsong_s.png";
                if (achievements >= 94.0) return "prober/mmd_player_rtsong_aaa.png";
                if (achievements >= 90.0) return "prober/mmd_player_rtsong_aa.png";
                if (achievements >= 80.0) return "prober/mmd_player_rtsong_a.png";
                if (achievements >= 75.0) return "prober/mmd_player_rtsong_bbb.png";
                if (achievements >= 70.0) return "prober/mmd_player_rtsong_bb.png";
                if (achievements >= 60.0) return "prober/mmd_player_rtsong_b.png";
                if (achievements >= 50.0) return "prober/mmd_player_rtsong_c.png";
                return "prober/mmd_player_rtsong_d.png";
        }
    }

    public String getTypeAsset() {
        return "DX".equalsIgnoreCase(type)
                ? "prober/mmd_player_rtsong_icon_dx.png"
                : "prober/mmd_player_rtsong_icon_standard.png";
    }

    public String getRatingBoardAsset() {
        switch (levelIndex) {
            case 0: return "prober/mmd_rating_board_bsc.png";
            case 1: return "prober/mmd_rating_board_adv.png";
            case 2: return "prober/mmd_rating_board_exp.png";
            case 3: return "prober/mmd_rating_board_mas.png";
            default: return "prober/mmd_rating_board_rem.png";
        }
    }

    public String getRatingDiffAsset() {
        switch (levelIndex) {
            case 0: return "prober/mmd_rating_diff_basic.png";
            case 1: return "prober/mmd_rating_diff_advanced.png";
            case 2: return "prober/mmd_rating_diff_expert.png";
            case 3: return "prober/mmd_rating_diff_master.png";
            default: return "prober/mmd_rating_diff_remaster.png";
        }
    }

    public String diffShortLabel() {
        switch (levelIndex) {
            case 0: return "BASIC";
            case 1: return "ADVANCED";
            case 2: return "EXPERT";
            case 3: return "MASTER";
            default: return "Re:MASTER";
        }
    }
}
