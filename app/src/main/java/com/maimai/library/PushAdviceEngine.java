package com.maimai.library;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Practical push-rating recommendation engine.
 * Computes realistic B50-near constant ranges and filters/ranks:
 *  1) Already-played charts near the player's B50 constant range OR high-constant charts
 *     where the player actually achieved a competitive high score;
 *  2) Unplayed / low-score charts from the catalog within the player's B50 constant range,
 *     prioritizing favorable community fit_diff ("水曲") when chart_stats are available.
 */
public class PushAdviceEngine {

    private static final int[] MILESTONES_X10000 = {970000, 980000, 990000, 995000, 1000000, 1005000};

    public static class RecordItem {
        public int songId;
        public String songKey = "";
        public String title = "";
        public String type = "";
        public int levelIndex;
        public String diffLabel = "";
        public double ds;
        public double achievements;
        public int rating;
        public double fitDiff;
        public double globalAvg;
        public double statCnt;
    }

    public static class ChartItem {
        public int songId;
        public String songKey = "";
        public String title = "";
        public String type = "";
        public int levelIndex;
        public String diffLabel = "";
        public double ds;
        public double fitDiff;
        public double globalAvg;
        public double statCnt;
        public double sssRate = -1.0;
    }

    public static class PlayedAdvice {
        public RecordItem record;
        public boolean highScoreHighDs;
        public int baseRating;
        public int firstGain;
        public int firstTargetX10000;
        public double firstGapPct;
        public int realisticGain;
        public int realisticTargetX10000;
        public double realisticGapPct;
        public int sssGain;
        public int sssRating;
        public int ssspGain;
        public int ssspRating;
        public double score;
    }

    public static class CatalogAdvice {
        public ChartItem chart;
        public double prevAchievements; // < 0 if unplayed
        public int targetX10000;
        public int targetRating;
        public int targetGain;
        public int sssRating;
        public int sssGain;
        public int ssspRating;
        public int ssspGain;
        public double score;
    }

    public static class AdvicePlan {
        public boolean isNew;
        public int poolLimit;
        public int poolCount;
        public int floorRating;
        public int b50AvgRating;
        public double b50MedianDs;
        public double b50AvgAchi;
        public double sweetLowDs;
        public double sweetHighDs;
        public double catalogLowDs;
        public double catalogHighDs;
        public final List<PlayedAdvice> playedList = new ArrayList<>();
        public final List<CatalogAdvice> catalogList = new ArrayList<>();
    }

    public static AdvicePlan compute(
            boolean isNew,
            List<RecordItem> b35,
            List<RecordItem> b15,
            List<RecordItem> poolPlayed,
            List<ChartItem> poolCatalog,
            int maxPlayed,
            int maxCatalog) {

        AdvicePlan plan = new AdvicePlan();
        plan.isNew = isNew;
        plan.poolLimit = isNew ? 15 : 35;

        List<RecordItem> activeTop = isNew ? b15 : b35;
        if (activeTop == null) activeTop = Collections.emptyList();
        if (poolPlayed == null) poolPlayed = Collections.emptyList();
        if (poolCatalog == null) poolCatalog = Collections.emptyList();

        plan.poolCount = activeTop.size();
        boolean poolFull = activeTop.size() >= plan.poolLimit;
        int floor = poolFull ? activeTop.get(plan.poolLimit - 1).rating : 0;
        plan.floorRating = floor;

        // Gather B50 baseline records (B35 + B15)
        List<RecordItem> b50 = new ArrayList<>();
        if (b35 != null) {
            for (RecordItem r : b35) if (r != null && r.ds > 0) b50.add(r);
        }
        if (b15 != null) {
            for (RecordItem r : b15) if (r != null && r.ds > 0) b50.add(r);
        }
        if (b50.isEmpty()) {
            for (RecordItem r : poolPlayed) if (r != null && r.ds > 0) b50.add(r);
        }

        List<Double> b50Ds = new ArrayList<>(b50.size());
        double achiSum = 0.0;
        long raSum = 0L;
        for (RecordItem r : b50) {
            b50Ds.add(r.ds);
            achiSum += Math.min(101.0, Math.max(0.0, r.achievements));
            raSum += r.rating;
        }
        Collections.sort(b50Ds);

        double b50P25 = b50Ds.isEmpty() ? 10.0 : percentile(b50Ds, 0.25);
        double b50Med = b50Ds.isEmpty() ? 10.0 : percentile(b50Ds, 0.50);
        double b50P75 = b50Ds.isEmpty() ? 10.5 : percentile(b50Ds, 0.75);
        double b50AvgAchi = b50.isEmpty() ? 98.0 : (achiSum / b50.size());
        int b50AvgRa = b50.isEmpty() ? 0 : (int) Math.round((double) raSum / b50.size());

        plan.b50MedianDs = round1(b50Med);
        plan.b50AvgAchi = b50AvgAchi;
        plan.b50AvgRating = b50AvgRa;

        // Active-pool constant stats when sufficient samples exist
        List<Double> poolDs = new ArrayList<>();
        for (RecordItem r : activeTop) {
            if (r != null && r.ds > 0) poolDs.add(r.ds);
        }
        Collections.sort(poolDs);

        double refMed = b50Med;
        double refP25 = b50P25;
        double refP75 = b50P75;
        if (poolDs.size() >= 8) {
            refMed = 0.5 * percentile(poolDs, 0.50) + 0.5 * b50Med;
            refP25 = Math.min(b50P25, percentile(poolDs, 0.25));
            refP75 = Math.max(b50P75, percentile(poolDs, 0.75));
        }
        refMed = round1(refMed);
        refP25 = round1(refP25);
        refP75 = round1(refP75);

        double minSsspDs = floor > 0 ? minDsGreaterThan(floor, 1005000) : Math.max(1.0, round1(refMed - 0.5));
        double minSssDs = floor > 0 ? minDsGreaterThan(floor, 1000000) : round1(refMed + 0.2);

        double sweetLow;
        double sweetHigh;
        if (floor > 0) {
            sweetLow = minSsspDs;
            double sssAnchor = (minSssDs <= 15.0) ? round1(minSssDs + 0.1) : 15.0;
            sweetHigh = Math.max(round1(refP75 + 0.2), sssAnchor);
            sweetHigh = Math.min(sweetHigh, Math.max(round1(refMed + 0.5), sssAnchor));
            sweetHigh = Math.min(15.0, Math.max(sweetHigh, Math.min(15.0, round1(sweetLow + 0.4))));
        } else {
            sweetLow = Math.max(1.0, round1(Math.min(refP25, refMed) - 0.4));
            sweetHigh = Math.min(15.0, round1(Math.max(refP75, refMed) + 0.3));
            sweetHigh = Math.min(15.0, Math.max(sweetHigh, Math.min(15.0, round1(sweetLow + 0.4))));
        }
        plan.sweetLowDs = sweetLow;
        plan.sweetHighDs = sweetHigh;

        double catalogLow = sweetLow;
        if (floor > 0 && refP25 - sweetLow > 0.7) {
            catalogLow = Math.max(sweetLow, round1(refP25 - 0.5));
        }
        double catalogHigh = floor > 0
                ? Math.min(sweetHigh, round1(Math.max(refMed + 0.3, Math.min(15.0, minSssDs))))
                : sweetHigh;
        if (catalogHigh < catalogLow) catalogHigh = sweetHigh;
        plan.catalogLowDs = catalogLow;
        plan.catalogHighDs = catalogHigh;

        // Deduplicate poolPlayed by (songId, levelIndex) keeping highest achievement
        Map<String, RecordItem> dedupPlayed = new HashMap<>();
        Map<String, RecordItem> playedBySongTypeDiff = new HashMap<>();
        for (RecordItem r : poolPlayed) {
            if (r == null || r.ds <= 0 || r.levelIndex < 0 || r.levelIndex > 4) continue;
            String k = r.songId + ":" + r.levelIndex;
            RecordItem prev = dedupPlayed.get(k);
            if (prev == null || r.achievements > prev.achievements) {
                dedupPlayed.put(k, r);
            }
            if (r.songKey != null && !r.songKey.isEmpty()) {
                String k2 = r.songKey + "|" + normType(r.type) + "|" + r.levelIndex;
                RecordItem prev2 = playedBySongTypeDiff.get(k2);
                if (prev2 == null || r.achievements > prev2.achievements) {
                    playedBySongTypeDiff.put(k2, r);
                }
            }
        }

        // 1) Played recommendations (primary pass, then optional relaxed near-B50 fallback)
        List<PlayedAdvice> playedCands = collectPlayedCandidates(
                dedupPlayed.values(), floor, refMed, b50AvgAchi, sweetLow, sweetHigh, false);
        if (playedCands.size() < 3) {
            List<PlayedAdvice> relaxed = collectPlayedCandidates(
                    dedupPlayed.values(), floor, refMed, b50AvgAchi, sweetLow, sweetHigh, true);
            if (relaxed.size() > playedCands.size()) {
                playedCands = relaxed;
            }
        }
        Collections.sort(playedCands, new Comparator<PlayedAdvice>() {
            public int compare(PlayedAdvice a, PlayedAdvice b) {
                int c = Double.compare(b.score, a.score);
                if (c != 0) return c;
                c = Double.compare(a.firstGapPct, b.firstGapPct);
                if (c != 0) return c;
                return Integer.compare(b.realisticGain, a.realisticGain);
            }
        });
        int pLimit = Math.min(maxPlayed, playedCands.size());
        Set<String> shownKeys = new HashSet<>();
        for (int i = 0; i < pLimit; i++) {
            PlayedAdvice pa = playedCands.get(i);
            plan.playedList.add(pa);
            shownKeys.add(pa.record.songId + ":" + pa.record.levelIndex);
            if (pa.record.songKey != null && !pa.record.songKey.isEmpty()) {
                shownKeys.add(pa.record.songKey + "|" + normType(pa.record.type) + "|" + pa.record.levelIndex);
            }
        }

        // 2) Catalog recommendations around B50 constant range (unplayed or low/unpushed plays)
        List<CatalogAdvice> strictCat = collectCatalogCandidates(
                poolCatalog, dedupPlayed, playedBySongTypeDiff, shownKeys,
                floor, refMed, catalogLow, catalogHigh, false);
        if (strictCat.size() < 5) {
            List<CatalogAdvice> relaxedCat = collectCatalogCandidates(
                    poolCatalog, dedupPlayed, playedBySongTypeDiff, shownKeys,
                    floor, refMed, catalogLow, catalogHigh, true);
            if (relaxedCat.size() > strictCat.size()) {
                strictCat = relaxedCat;
            }
        }
        int cLimit = Math.min(maxCatalog, strictCat.size());
        for (int i = 0; i < cLimit; i++) {
            plan.catalogList.add(strictCat.get(i));
        }

        return plan;
    }

    private static List<CatalogAdvice> collectCatalogCandidates(
            List<ChartItem> poolCatalog,
            Map<String, RecordItem> dedupPlayed,
            Map<String, RecordItem> playedBySongTypeDiff,
            Set<String> shownKeys,
            int floor,
            double refMed,
            double catalogLow,
            double catalogHigh,
            boolean allowHardFitDiff) {

        Map<String, CatalogAdvice> bestPerSong = new HashMap<>();
        double idealDs = Math.min(catalogHigh, Math.max(catalogLow + 0.1, refMed));
        double maxAllowedFit = Math.max(catalogHigh + 0.15, refMed + 0.55);

        for (ChartItem ch : poolCatalog) {
            if (ch == null || ch.ds <= 0 || ch.levelIndex < 0 || ch.levelIndex > 4) continue;
            if (ch.ds < catalogLow - 0.001 || ch.ds > catalogHigh + 0.001) continue;
            if (!allowHardFitDiff && ch.fitDiff > 0 && ch.statCnt >= 30 && ch.fitDiff > maxAllowedFit) continue;

            int lx10 = (int) Math.round(ch.ds * 10.0);
            int ssspRa = RatingCalc.achievementToRating(lx10, 1005000);
            if (ssspRa <= floor) continue;

            String k1 = ch.songId + ":" + ch.levelIndex;
            String k2 = (ch.songKey != null && !ch.songKey.isEmpty())
                    ? (ch.songKey + "|" + normType(ch.type) + "|" + ch.levelIndex) : "";
            if (shownKeys.contains(k1) || (!k2.isEmpty() && shownKeys.contains(k2))) continue;

            RecordItem prev = dedupPlayed.get(k1);
            if (prev == null && !k2.isEmpty()) prev = playedBySongTypeDiff.get(k2);
            if (prev != null) {
                if (floor > 0 && prev.rating >= floor) continue;
                if (prev.achievements >= 98.0) continue;
            }

            int sssRa = RatingCalc.achievementToRating(lx10, 1000000);
            int sssGain = Math.max(0, sssRa - floor);
            int ssspGain = ssspRa - floor;
            int targetM = (sssGain > 0 && ch.ds > refMed + 0.25) ? 1000000 : 1005000;
            int targetRa = (targetM == 1000000) ? sssRa : ssspRa;
            int targetGain = targetRa - floor;

            double dsDelta = ch.ds - idealDs;
            double dsMatchScore = 10.0 - (dsDelta > 0 ? dsDelta * 22.0 : (-dsDelta) * 16.0);
            double gainScore = Math.min(10.0, targetGain) * 0.55;
            double statScore = 0.0;
            if (ch.fitDiff > 0) {
                double water = ch.ds - ch.fitDiff;
                statScore += Math.max(-6.0, Math.min(10.0, water * 14.0));
                if (ch.fitDiff > refMed + 0.4) {
                    statScore -= (ch.fitDiff - (refMed + 0.4)) * 8.0;
                }
            }
            if (ch.sssRate >= 0) {
                statScore += Math.min(5.0, ch.sssRate * 12.0);
            } else if (ch.globalAvg > 0) {
                statScore += Math.max(-4.0, Math.min(5.0, (ch.globalAvg - 97.5) * 1.5));
            }
            if (ch.statCnt > 0 && ch.statCnt < 30) {
                statScore -= 4.0;
            } else if (ch.statCnt >= 100) {
                statScore += Math.min(2.5, Math.log10(ch.statCnt) - 1.5);
            }
            double unplayedBonus = (prev == null) ? 2.5 : 0.0;
            double diffBonus = (ch.levelIndex == 3) ? 1.0 : (ch.levelIndex == 2 ? 0.5 : 0.0);

            CatalogAdvice ca = new CatalogAdvice();
            ca.chart = ch;
            ca.prevAchievements = prev == null ? -1.0 : prev.achievements;
            ca.targetX10000 = targetM;
            ca.targetRating = targetRa;
            ca.targetGain = targetGain;
            ca.sssRating = sssRa;
            ca.sssGain = sssGain;
            ca.ssspRating = ssspRa;
            ca.ssspGain = ssspGain;
            ca.score = dsMatchScore + gainScore + statScore + unplayedBonus + diffBonus;

            String songGroupKey = (ch.songKey != null && !ch.songKey.isEmpty()) ? ch.songKey : ("id:" + ch.songId);
            CatalogAdvice existing = bestPerSong.get(songGroupKey);
            if (existing == null || ca.score > existing.score) {
                bestPerSong.put(songGroupKey, ca);
            }
        }

        List<CatalogAdvice> catList = new ArrayList<>(bestPerSong.values());
        Collections.sort(catList, new Comparator<CatalogAdvice>() {
            public int compare(CatalogAdvice a, CatalogAdvice b) {
                int c = Double.compare(b.score, a.score);
                if (c != 0) return c;
                return Integer.compare(b.targetGain, a.targetGain);
            }
        });
        return catList;
    }

    private static List<PlayedAdvice> collectPlayedCandidates(
            Iterable<RecordItem> records,
            int floor,
            double refMed,
            double b50AvgAchi,
            double sweetLow,
            double sweetHigh,
            boolean relaxedNear) {

        List<PlayedAdvice> out = new ArrayList<>();
        double minHighAchi = (floor >= 270 || b50AvgAchi >= 98.5) ? 99.0 : Math.max(97.5, b50AvgAchi - 0.5);
        double maxHighGap = (floor >= 270 || b50AvgAchi >= 98.5) ? 1.0 : 1.2;

        double maxNearGap = relaxedNear
                ? 6.0
                : (b50AvgAchi >= 99.0 ? 2.2 : (b50AvgAchi >= 97.5 ? 3.0 : 4.5));
        double minNearAchi = relaxedNear
                ? 80.0
                : (b50AvgAchi >= 98.5 ? 95.0 : (b50AvgAchi >= 96.5 ? 92.0 : 85.0));

        for (RecordItem r : records) {
            if (r.achievements >= 100.5) continue;
            int lx10 = (int) Math.round(r.ds * 10.0);
            int curRa = r.rating;
            int base = Math.max(curRa, floor);
            int sssRa = RatingCalc.achievementToRating(lx10, 1000000);
            int ssspRa = RatingCalc.achievementToRating(lx10, 1005000);
            if (ssspRa <= base) continue;

            int firstBeatM = -1;
            int firstGain = 0;
            for (int m : MILESTONES_X10000) {
                if (m / 10000.0 <= r.achievements + 1e-6) continue;
                int raAtM = RatingCalc.achievementToRating(lx10, m);
                if (raAtM > base) {
                    firstBeatM = m;
                    firstGain = raAtM - base;
                    break;
                }
            }
            if (firstBeatM < 0) continue;
            double firstGap = (firstBeatM / 10000.0) - r.achievements;

            boolean isNearB50 = (r.ds >= sweetLow - 0.001 && r.ds <= sweetHigh + 0.001);
            boolean isHighScoreHighDs = false;
            if (r.ds > sweetHigh + 0.001) {
                if (r.achievements >= minHighAchi
                        && (floor == 0 || curRa >= floor - 10)
                        && firstGap <= maxHighGap) {
                    isHighScoreHighDs = true;
                }
            }
            if (!isNearB50 && !isHighScoreHighDs) continue;
            if (isNearB50 && (r.achievements < minNearAchi || firstGap > maxNearGap)) continue;

            int realTargetM;
            if (isNearB50) {
                if (r.ds <= refMed + 0.25) {
                    if (r.achievements >= 99.4) {
                        realTargetM = 1005000;
                    } else if (r.achievements >= 98.5 && sssRa > base) {
                        realTargetM = 1000000;
                    } else {
                        realTargetM = firstBeatM;
                    }
                } else {
                    if (r.achievements >= 100.0) {
                        realTargetM = 1005000;
                    } else if (r.achievements >= 99.3 && sssRa > base) {
                        realTargetM = 1000000;
                    } else {
                        realTargetM = firstBeatM;
                    }
                }
            } else {
                if (r.achievements >= 100.0) {
                    realTargetM = 1005000;
                } else if (r.achievements >= 99.4 && sssRa > base) {
                    realTargetM = 1000000;
                } else {
                    realTargetM = firstBeatM;
                }
            }
            if (realTargetM < firstBeatM) realTargetM = firstBeatM;

            int realRa = RatingCalc.achievementToRating(lx10, realTargetM);
            int realGain = realRa - base;
            double realGap = (realTargetM / 10000.0) - r.achievements;
            double ssspGap = 100.5 - r.achievements;
            int ssspGainVal = ssspRa - base;
            double effGain = (isNearB50 && r.achievements >= 99.5)
                    ? (0.7 * realGain + 0.3 * ssspGainVal)
                    : realGain;
            double effGap = (isNearB50 && r.achievements >= 99.5)
                    ? (0.7 * realGap + 0.3 * ssspGap)
                    : realGap;

            double dsDistPenalty = isNearB50
                    ? Math.max(0.0, r.ds - refMed) * 2.0
                    : Math.max(0.0, r.ds - sweetHigh) * 4.5;
            double achiBonus = r.achievements >= 100.0 ? 5.5
                    : (r.achievements >= 99.5 ? 3.5
                    : (r.achievements >= 99.0 ? 1.5
                    : -Math.max(0.0, 99.0 - r.achievements) * 2.0));
            double waterBonus = 0.0;
            if (r.fitDiff > 0) {
                double diff = r.ds - r.fitDiff;
                waterBonus = Math.max(-3.0, Math.min(4.0, diff * 6.0));
            }
            double score = effGain * 1.4
                    + firstGain * 0.6
                    - firstGap * 7.5
                    - effGap * 3.0
                    + (isNearB50 ? 4.0 : 2.0)
                    + achiBonus
                    - dsDistPenalty
                    + waterBonus;

            PlayedAdvice pa = new PlayedAdvice();
            pa.record = r;
            pa.highScoreHighDs = isHighScoreHighDs;
            pa.baseRating = base;
            pa.firstGain = firstGain;
            pa.firstTargetX10000 = firstBeatM;
            pa.firstGapPct = firstGap;
            pa.realisticGain = realGain;
            pa.realisticTargetX10000 = realTargetM;
            pa.realisticGapPct = realGap;
            pa.sssRating = sssRa;
            pa.sssGain = Math.max(0, sssRa - base);
            pa.ssspRating = ssspRa;
            pa.ssspGain = ssspGainVal;
            pa.score = score;
            out.add(pa);
        }
        return out;
    }

    public static String milestoneShortName(int achiX10000) {
        switch (achiX10000) {
            case 1005000: return "鸟加";
            case 1000000: return "鸟";
            case 995000: return "SS+";
            case 990000: return "SS";
            case 980000: return "S+";
            case 970000: return "S";
            default: return String.format(Locale.US, "%.1f%%", achiX10000 / 10000.0);
        }
    }

    private static double minDsGreaterThan(int floor, int achiX10000) {
        for (int lx10 = 10; lx10 <= 150; lx10++) {
            if (RatingCalc.achievementToRating(lx10, achiX10000) > floor) {
                return lx10 / 10.0;
            }
        }
        return 15.5;
    }

    private static double percentile(List<Double> sorted, double p) {
        if (sorted.isEmpty()) return 0.0;
        double idx = p * (sorted.size() - 1);
        int lo = (int) Math.floor(idx);
        int hi = (int) Math.ceil(idx);
        if (lo == hi) return sorted.get(lo);
        double frac = idx - lo;
        return sorted.get(lo) * (1.0 - frac) + sorted.get(hi) * frac;
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private static String normType(String t) {
        if (t == null) return "";
        if ("STD".equalsIgnoreCase(t) || "SD".equalsIgnoreCase(t)) return "STD";
        if ("DX".equalsIgnoreCase(t)) return "DX";
        return t.toUpperCase(Locale.ROOT);
    }
}
