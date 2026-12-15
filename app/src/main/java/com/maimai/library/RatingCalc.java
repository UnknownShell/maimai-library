package com.maimai.library;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Exact Rating calculation & target-rating reverse lookup ported from MaimaiData. */
public class RatingCalc {

    public static class Row {
        public final float innerLevel;
        public final String achievement;
        public final int singleRating;
        public final int totalRating;

        public Row(float innerLevel, String achievement, int singleRating, int totalRating) {
            this.innerLevel = innerLevel;
            this.achievement = achievement;
            this.singleRating = singleRating;
            this.totalRating = totalRating;
        }
    }

    /**
     * Computes single-song rating from constant * 10 (e.g. 145 for 14.5)
     * and achievement * 10000 (e.g. 1005000 for 100.5000%).
     */
    public static int achievementToRating(int levelX10, int achiX10000) {
        double i;
        if (achiX10000 >= 1005000) {
            i = 22.4;
        } else if (achiX10000 == 1004999) {
            i = 22.2;
        } else if (achiX10000 >= 1000000) {
            i = 21.6;
        } else if (achiX10000 == 999999) {
            i = 21.4;
        } else if (achiX10000 >= 995000) {
            i = 21.1;
        } else if (achiX10000 >= 990000) {
            i = 20.8;
        } else if (achiX10000 >= 980000) {
            i = 20.3;
        } else if (achiX10000 >= 970000) {
            i = 20.0;
        } else if (achiX10000 >= 940000) {
            i = 16.8;
        } else if (achiX10000 >= 900000) {
            i = 15.2;
        } else if (achiX10000 >= 800000) {
            i = 13.6;
        } else if (achiX10000 >= 750000) {
            i = 12.0;
        } else if (achiX10000 >= 700000) {
            i = 11.2;
        } else if (achiX10000 >= 600000) {
            i = 9.6;
        } else if (achiX10000 >= 500000) {
            i = 8.0;
        } else {
            i = 0.0;
        }
        double temp = (double) Math.min(achiX10000, 1005000) * (double) levelX10 * i;
        return (int) (temp / 10000000.0);
    }

    public static int getReachableLevel(int singleRating) {
        for (int i = 10; i <= 150; i++) {
            if (singleRating < achievementToRating(i, 1005000)) {
                return i;
            }
        }
        return 0;
    }

    public static int getReachableAchievement(int levelX10, int singleRating) {
        int maxAchi = 1010000;
        int minAchi = 0;
        if (achievementToRating(levelX10, 1005000) < singleRating) {
            return 1010001;
        }
        for (int n = 0; n <= 20; n++) {
            if (maxAchi - minAchi >= 2) {
                int tempAchi = (int) Math.floor((maxAchi + (double) minAchi) / 2.0);
                if (achievementToRating(levelX10, tempAchi) < singleRating) {
                    minAchi = tempAchi;
                } else {
                    maxAchi = tempAchi;
                }
            }
        }
        return maxAchi;
    }

    public static List<Row> computeTargetTable(int targetRating) {
        List<Row> list = new ArrayList<>();
        if (targetRating <= 0) return list;
        int rating = targetRating / 50;
        int minLv = getReachableLevel(rating);
        Map<Integer, Integer> map = new LinkedHashMap<>();
        for (int i = 150; i >= minLv; i--) {
            int reach = getReachableAchievement(i, rating);
            if (reach == 800000 || reach == 900000 || reach == 940000
                    || (reach >= 970000 && reach <= 1010000)) {
                map.put(reach, i);
            }
        }
        for (Map.Entry<Integer, Integer> e : map.entrySet()) {
            int achi = e.getKey();
            int lv = e.getValue();
            int single = achievementToRating(lv, achi);
            list.add(new Row(
                    lv / 10f,
                    String.format(Locale.getDefault(), "%.4f%%", achi / 10000f),
                    single,
                    single * 50
            ));
        }
        return list;
    }
}
