import org.json.*;
import java.nio.file.*;
import java.util.*;

public class SmokeTest {
    static List<JSONObject> songs = new ArrayList<>();
    static List<String> hay = new ArrayList<>();

    static String joinLower(JSONArray a) {
        if (a == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length(); i++) { if (i > 0) b.append(' '); b.append(a.optString(i)); }
        return b.toString().toLowerCase();
    }

    public static void main(String[] args) throws Exception {
        String p = args[0];
        String s = new String(Files.readAllBytes(Paths.get(p)), "UTF-8");
        JSONObject root = new JSONObject(s);
        JSONArray arr = root.getJSONArray("songs");
        int sheets = 0, aliases = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            songs.add(o);
            sheets += o.getJSONArray("sheets").length();
            aliases += o.optJSONArray("aliases") == null ? 0 : o.getJSONArray("aliases").length();
            String h = (o.optString("title") + "\u0001" + o.optString("artist") + "\u0001"
                    + joinLower(o.optJSONArray("aliases")) + "\u0001" + joinLower(o.optJSONArray("acronyms"))
                    + "\u0001" + o.optString("reading") + "\u0001" + o.optString("id") + "\u0001"
                    + o.optString("category") + "\u0001" + o.optString("version")).toLowerCase();
            hay.add(h);
        }
        System.out.println("songs=" + songs.size() + " sheets=" + sheets + " aliases=" + aliases);
        // schema check on first song + sheet
        JSONObject s0 = songs.get(0);
        JSONObject sh0 = s0.getJSONArray("sheets").getJSONObject(0);
        String[] songKeys = {"id","title","artist","category","version","bpm","isNew","isLocked","reading","aliases","acronyms","sheets"};
        for (String k : songKeys) if (!s0.has(k)) System.out.println("MISSING song key: " + k);
        String[] shKeys = {"type","typeName","diff","color","level","internal","designer","notes","version","date","special","multiver","servers","tags","comment"};
        for (String k : shKeys) if (!sh0.has(k)) System.out.println("MISSING sheet key: " + k);
        // tag structure
        for (int i=0;i<songs.size();i++){ JSONArray shs=songs.get(i).getJSONArray("sheets");
            for(int j=0;j<shs.length();j++){ JSONArray tg=shs.getJSONObject(j).optJSONArray("tags");
                if(tg!=null&&tg.length()>0){ JSONObject t=tg.getJSONObject(0);
                    if(!t.has("n")||!t.has("c")) System.out.println("BAD tag struct: "+t); 
                    else System.out.println("tag sample ok: "+t); i=songs.size(); break; } } }

        check("夜に駆ける", "夜に駆ける");
        check("Yoru ni Kakeru", "夜に駆ける");
        check("让其响彻", "ヒビカセ");
        check("yoasobi", "夜に駆ける");
        check("Aizu", null); // random
        check("zzzqqqnothing", null);
    }

    static void check(String q, String expectTitleSubstr) {
        String[] toks = q.trim().toLowerCase().split("\\s+");
        List<Integer> hits = new ArrayList<>();
        for (int i = 0; i < songs.size(); i++) {
            boolean ok = true;
            for (String t : toks) if (!hay.get(i).contains(t)) { ok = false; break; }
            if (ok) hits.add(i);
        }
        String first = hits.isEmpty() ? "-" : songs.get(hits.get(0)).optString("title");
        boolean pass = expectTitleSubstr == null ? hits.isEmpty() : (!hits.isEmpty() && first.contains(expectTitleSubstr));
        System.out.println((pass ? "PASS" : "FAIL") + " q='" + q + "' hits=" + hits.size() + " first='" + first + "'");
    }
}
