package com.extr.service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Pattern;

import org.jsoup.parser.Parser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.extr.domain.question.Question;
import com.extr.domain.question.QuestionContent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thoughtworks.xstream.XStream;
import com.thoughtworks.xstream.io.xml.DomDriver;

/** One immutable snapshot per request. No stale stored hashes after editing/deleting old XML. */
@Service
public class QuestionDuplicateCheck {
    static final double THRESHOLD = 85;
    private static final Pattern BLANK = Pattern.compile("[（(]\\h*[）)]|_{2,}");
    private static final Pattern SPACE = Pattern.compile("[\\p{Z}\\s]+");
    private static final ObjectMapper JSON = new ObjectMapper();
    private final JdbcTemplate db;
    private final XStream xml = new XStream(new DomDriver());

    public QuestionDuplicateCheck(JdbcTemplate db) {
        this.db = db;
        xml.allowTypes(new Class<?>[]{QuestionContent.class, LinkedHashMap.class, HashMap.class});
        xml.processAnnotations(QuestionContent.class);
    }

    public record ImportRequest(String filePath, boolean importImages, String token, Map<Integer,String> decisions) {}
    public record Row(int row, Question question, byte[] image) {}
    public record Item(int id, int row, int type, String title, Map<String,String> options, String answer,
                       boolean images, String category, String topic, String subtopic, String stage,
                       float points, float difficulty, String analysis, String author, String group) {}
    public record Match(Item incoming, Item original, double similarity, boolean sameText, boolean sameAnswer,
                        boolean crossType, boolean autoSkip) {}
    public record Review(String token, int total, List<Match> matches, int unreadable) {}
    public record Outcome(Review review, int imported, int skipped) {}

    // The lock is held by the surrounding transaction until commit. All insertion paths
    // share this stable catalog row even when the question table itself is empty.
    public void lockWriters() {
        db.queryForObject("select id from et_question_type where id=1 for update", Integer.class);
    }

    public Review inspect(List<Row> rows, String source) {
        List<Fingerprint> prior = new ArrayList<>();
        MessageDigest stamp = digest();
        update(stamp, source);
        int[] unreadable = {0};
        db.query("""
            select q.id, q.content, q.question_type_id, q.answer, q.points, q.difficulty, q.analysis,
                q.category_l1, q.category_l2, q.category_l3, q.author_name, q.source_group,
                q.reference, q.examing_point, q.keyword, q.score_rule,
                (select max(s.stage_name) from et_question_2_answer_stage a
                    join et_answer_stage s on s.stage_id=a.stage_id where a.question_id=q.id) stage_name
            from et_question q order by q.id
            """, rs -> {
            int id = rs.getInt("id");
            String content = rs.getString("content");
            QuestionContent qc;
            try {
                qc = (QuestionContent) xml.fromXML(content);
                if (qc == null || text(qc.getTitle()).isBlank()) { unreadable[0]++; return; }
            } catch (RuntimeException ex) {
                unreadable[0]++;
                return;
            }
            Item item = item(id, 0, rs.getInt("question_type_id"), qc, rs.getString("answer"), false,
                    rs.getString("category_l1"), rs.getString("category_l2"), rs.getString("category_l3"),
                    rs.getString("stage_name"), rs.getFloat("points"), rs.getFloat("difficulty"),
                    rs.getString("analysis"), rs.getString("author_name"), rs.getString("source_group"));
            String extra = extra(rs.getString("reference"), rs.getString("examing_point"),
                    rs.getString("keyword"), rs.getString("score_rule"));
            update(stamp, List.of(item, extra, content));
            prior.add(new Fingerprint(item, extra, true));
        });
        List<Match> matches = new ArrayList<>();
        for (Row row : rows) {
            Question q = row.question();
            QuestionContent qc = q.getQuestionContent();
            if (qc == null || text(qc.getTitle()).isBlank()) throw new IllegalArgumentException("题干不能为空");
            Item incoming = item(0, row.row(), q.getQuestion_type_id(), qc, q.getAnswer(), row.image() != null,
                    q.getCategoryL1(), q.getCategoryL2(), q.getCategoryL3(), q.getStageName(), q.getPoints(),
                    q.getDifficulty(), q.getAnalysis(), q.getAuthorName(), q.getSourceGroup());
            String extra = extra(q.getReferenceName(), q.getExamingPoint(), q.getKeyword(), q.getScoreRule());
            update(stamp, List.of(incoming, extra, q.getContent(), q.getAnswerStageId(), q.getPointList()));
            if (row.image() != null) stamp.update(digest().digest(row.image()));
            Fingerprint next = new Fingerprint(incoming, extra, true);
            Match match = best(next, prior);
            if (match != null) {
                matches.add(match);
                // Do not silently discard the next row based on an undecided predecessor.
                next.stable = match.autoSkip();
            }
            prior.add(next);
        }
        return new Review(HexFormat.of().formatHex(stamp.digest()), rows.size(), matches, unreadable[0]);
    }

    private static Item item(int id, int row, int type, QuestionContent qc, String answer, boolean image,
                             String l1, String l2, String l3, String stage, float points, float difficulty,
                             String analysis, String author, String group) {
        Map<String,String> options = new TreeMap<>();
        if (qc.getChoiceList() != null) qc.getChoiceList().forEach((k,v) -> options.put(k, plain(v)));
        boolean images = image || !text(qc.getTitleImg()).isBlank() || (qc.getChoiceImgList() != null
                && qc.getChoiceImgList().values().stream().anyMatch(s -> !text(s).isBlank()));
        return new Item(id, row, type, plain(qc.getTitle()), options, text(answer), images, text(l1), text(l2),
                text(l3), text(stage), points, difficulty, text(analysis), text(author), text(group));
    }

    static String text(String s) { return Objects.toString(s, "").strip(); }
    private static String plain(String s) { return Parser.unescapeEntities(text(s), false); }
    private static String extra(String... values) {
        MessageDigest sha = digest();
        update(sha, Arrays.stream(values).map(QuestionDuplicateCheck::text).toList());
        return HexFormat.of().formatHex(sha.digest());
    }

    static String normalize(String value, boolean blanks) {
        String s = text(value);
        if (blanks) s = BLANK.matcher(s).replaceAll("（）");
        // Keep numbers, units, case, math operators, punctuation and word boundaries.
        StringBuilder out = new StringBuilder();
        s.codePoints().forEach(c -> out.appendCodePoint(c >= 0xff01 && c <= 0xff5e ? c - 0xfee0 : c));
        return SPACE.matcher(out).replaceAll(" ").strip()
                .replaceAll("(?<=[\\p{IsHan}()]) (?=[\\p{IsHan}()])", "");
    }

    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static void update(MessageDigest digest, Object value) {
        try { digest.update(JSON.writeValueAsBytes(value)); digest.update((byte) 0); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    // Exact, collision-free encoding of two consecutive Unicode code points.
    private static long[] grams(String s) {
        int[] cp = s.codePoints().toArray();
        if (cp.length < 2) return cp.length == 0 ? new long[0] : new long[]{-1L - cp[0]};
        long[] g = new long[cp.length-1];
        for (int i=1;i<cp.length;i++) g[i-1] = ((long)cp[i-1] << 21) | cp[i];
        Arrays.sort(g);
        return g;
    }
    static double dice(long[] a, long[] b) {
        if (a.length+b.length == 0) return 1;
        int matches=0, i=0, j=0;
        while (i<a.length && j<b.length) {
            if (a[i] == b[j]) { matches++; i++; j++; }
            else if (a[i] < b[j]) i++;
            else j++;
        }
        return (2.0*matches)/(a.length+b.length);
    }

    static final class Fingerprint {
        final Item item;
        final String stem, extra, hash;
        final List<String> choices, answer;
        final long[] titleGrams, optionGrams;
        boolean stable;

        Fingerprint(Item q, String extra, boolean stable) {
            item=q;
            this.extra=extra;
            this.stable=stable;
            stem = normalize(q.title(), q.type()==4);
            choices = q.options().values().stream().map(v -> normalize(v,false)).sorted().toList();
            MessageDigest sha = digest();
            update(sha, List.of(stem, choices));
            hash = HexFormat.of().formatHex(sha.digest());
            titleGrams = grams(stem);
            optionGrams = grams(String.join("\u0001", choices));
            if (choice()) {
                String keys = q.answer().replaceAll("[、,，\\s]", "").toUpperCase(Locale.ROOT);
                answer = keys.chars().mapToObj(c -> String.valueOf((char)c))
                        .map(k -> normalize(q.options().getOrDefault(k, "?" + k), false)).sorted().toList();
            } else if (q.type()==4) {
                answer = Arrays.stream(q.answer().split("\\|",-1)).map(String::strip).toList();
            } else answer = List.of(q.answer());
        }

        boolean choice() { return item.type()==1 || item.type()==2; }
        boolean sameDetails(Fingerprint other) {
            Item a=item, b=other.item;
            return !a.images() && !b.images() && !a.answer().isBlank() && a.type()==b.type()
                    && a.points()==b.points() && a.difficulty()==b.difficulty() && a.category().equals(b.category())
                    && a.topic().equals(b.topic()) && a.subtopic().equals(b.subtopic()) && a.stage().equals(b.stage())
                    && a.author().equals(b.author()) && a.group().equals(b.group()) && a.analysis().equals(b.analysis())
                    && extra.equals(other.extra);
        }
    }

    static Match best(Fingerprint q, List<Fingerprint> prior) {
        double highest=THRESHOLD;
        Fingerprint winner=null;
        int rank=-1;
        for (Fingerprint other : prior) {
            boolean sameType=q.item.type()==other.item.type();
            boolean exact=q.hash.equals(other.hash) && q.stem.equals(other.stem) && q.choices.equals(other.choices);
            double score=100;
            if (!exact) {
                double stem=dice(q.titleGrams, other.titleGrams);
                if (q.choice() && other.choice()) {
                    if (70*stem+30<=THRESHOLD) continue;
                    score=70*stem+30*dice(q.optionGrams, other.optionGrams);
                } else score=100*stem;
            }
            if (score<=THRESHOLD || score<highest) continue;
            // At equal similarity prefer same-type conflicts over safe defaults.
            int priority=(sameType?8:0)+(exact?4:0)+(!q.answer.equals(other.answer)?2:0)+(other.item.id()>0?1:0);
            if (score>highest || priority>rank) { highest=score; winner=other; rank=priority; }
        }
        if (winner==null) return null;
        boolean cross=q.item.type()!=winner.item.type();
        boolean same=q.hash.equals(winner.hash) && q.stem.equals(winner.stem) && q.choices.equals(winner.choices);
        boolean equal=q.answer.equals(winner.answer);
        double percent=same ? 100 : Math.max(85.1, Math.min(99.9, Math.round(highest*10)/10.0));
        return new Match(q.item,winner.item,percent,same,equal,cross,
                same && equal && !cross && winner.stable && q.sameDetails(winner));
    }
}
