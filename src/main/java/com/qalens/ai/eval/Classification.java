package com.qalens.ai.eval;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Accuracy, macro-F1, per-class precision/recall/F1 and a confusion matrix for one predictor. */
public final class Classification {

    private final List<String> truth = new ArrayList<>();
    private final List<String> predicted = new ArrayList<>();

    public void add(String actual, String guess) {
        truth.add(actual);
        predicted.add(guess);
    }

    public int size() {
        return truth.size();
    }

    public double accuracy() {
        if (truth.isEmpty()) {
            return 0;
        }
        int right = 0;
        for (int i = 0; i < truth.size(); i++) {
            if (truth.get(i).equals(predicted.get(i))) {
                right++;
            }
        }
        return (double) right / truth.size();
    }

    /** Per-class precision, recall, F1 and support, for every class seen in the truth or the predictions. */
    public Map<String, double[]> perClass() {
        Map<String, double[]> out = new LinkedHashMap<>();
        for (String c : labels()) {
            int tp = 0;
            int fp = 0;
            int fn = 0;
            for (int i = 0; i < truth.size(); i++) {
                boolean t = truth.get(i).equals(c);
                boolean p = predicted.get(i).equals(c);
                if (t && p) {
                    tp++;
                } else if (p) {
                    fp++;
                } else if (t) {
                    fn++;
                }
            }
            double precision = tp + fp == 0 ? 0 : (double) tp / (tp + fp);
            double recall = tp + fn == 0 ? 0 : (double) tp / (tp + fn);
            double f1 = precision + recall == 0 ? 0 : 2 * precision * recall / (precision + recall);
            out.put(c, new double[] {precision, recall, f1, tp + fn});
        }
        return out;
    }

    /** The mean F1 over the classes present in the truth, so rare classes count as much as common ones. */
    public double macroF1() {
        var truthClasses = new TreeSet<>(truth);
        return perClass().entrySet().stream().filter(e -> truthClasses.contains(e.getKey()))
                .mapToDouble(e -> e.getValue()[2]).average().orElse(0);
    }

    /** rows: actual class; columns: predicted class; both in {@link #labels()} order. */
    public int[][] confusion() {
        List<String> labels = labels();
        int[][] m = new int[labels.size()][labels.size()];
        for (int i = 0; i < truth.size(); i++) {
            m[labels.indexOf(truth.get(i))][labels.indexOf(predicted.get(i))]++;
        }
        return m;
    }

    public List<String> labels() {
        var all = new TreeSet<String>(truth);
        all.addAll(predicted);
        return new ArrayList<>(all);
    }
}
