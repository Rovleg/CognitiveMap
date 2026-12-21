package com.example.demo.service;

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Локальный CPU-инференс эмбеддингов через ONNX Runtime и токенизатор DJL. */
public class NeuralSearch implements AutoCloseable {
    private static final int CHUNK_STEP = 110;
    private static final int CHUNK_BODY_MAX = 126;

    public record Document(String id, String text) {
    }

    public record Match(String id, double score) {
    }

    private record Cached(String text, List<float[]> vectors) {
    }

    private final OrtEnvironment env;
    private final OrtSession session;
    private final HuggingFaceTokenizer tokenizer;
    private final Map<String, Cached> cache = new HashMap<>();

    public NeuralSearch(Path directory) throws Exception {
        System.setProperty("ai.djl.offline", "true");
        System.setProperty("OPT_OUT_TRACKING", "true");
        System.setProperty("DJL_CACHE_DIR", Path.of("data/native-cache").toAbsolutePath().toString());

        Path modelPath = directory.resolve("model_quantized.onnx");
        if (!Files.isRegularFile(modelPath)) {
            throw new IOException("Не найдена встроенная модель. Распакуйте всю папку приложения вместе с models.");
        }

        Map<String, String> tokenizerOptions = Map.of(
                "truncation", "false",
                "padding", "false",
                "maxLength", "512"
        );
        this.tokenizer = HuggingFaceTokenizer.newInstance(directory.resolve("tokenizer.json"), tokenizerOptions);
        this.env = OrtEnvironment.getEnvironment();
        this.session = createSession(env, modelPath);
    }

    private static OrtSession createSession(OrtEnvironment env, Path modelPath) throws Exception {
        try (var options = new OrtSession.SessionOptions()) {
            int threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
            options.setIntraOpNumThreads(threads);
            options.setInterOpNumThreads(1);
            return env.createSession(modelPath.toString(), options);
        }
    }

    public List<float[]> embed(String text) throws Exception {
        long[] allTokens = tokenizer.encode(text).getIds();
        List<float[]> vectors = new ArrayList<>();
        long bosToken = allTokens[0];
        long eosToken = allTokens[allTokens.length - 1];
        int limit = Math.max(2, allTokens.length - 1);

        for (int from = 1; from < limit; from += CHUNK_STEP) {
            int end = Math.min(allTokens.length - 1, from + CHUNK_BODY_MAX);
            long[] chunkIds = buildChunkIds(allTokens, bosToken, eosToken, from, end);
            vectors.add(encodeChunk(chunkIds));
            if (end >= allTokens.length - 1) {
                break;
            }
        }
        return vectors;
    }

    private static long[] buildChunkIds(long[] allTokens, long bos, long eos, int from, int end) {
        int bodyLen = Math.max(0, end - from);
        long[] ids = new long[bodyLen + 2];
        ids[0] = bos;
        if (bodyLen > 0) {
            System.arraycopy(allTokens, from, ids, 1, bodyLen);
        }
        ids[ids.length - 1] = eos;
        return ids;
    }

    private float[] encodeChunk(long[] ids) throws Exception {
        int len = ids.length;
        long[] mask = new long[len];
        long[] tokenTypes = new long[len];
        Arrays.fill(mask, 1L);

        try (var inputIds = OnnxTensor.createTensor(env, new long[][]{ids});
             var attentionMask = OnnxTensor.createTensor(env, new long[][]{mask});
             var typeIds = OnnxTensor.createTensor(env, new long[][]{tokenTypes})) {

            Map<String, OnnxTensor> inputs = new HashMap<>();
            inputs.put("input_ids", inputIds);
            inputs.put("attention_mask", attentionMask);
            if (session.getInputNames().contains("token_type_ids")) {
                inputs.put("token_type_ids", typeIds);
            }

            try (var outputs = session.run(inputs)) {
                float[][][] hidden = (float[][][]) outputs.get(0).getValue();
                return meanPoolAndNormalize(hidden[0], len);
            }
        }
    }

    private static float[] meanPoolAndNormalize(float[][] tokens, int tokenCount) {
        float[] vector = new float[tokens[0].length];
        for (float[] token : tokens) {
            for (int j = 0; j < vector.length; j++) {
                vector[j] += token[j] / tokenCount;
            }
        }

        double normSq = 0.0;
        for (float value : vector) {
            normSq += (double) value * value;
        }
        double norm = Math.sqrt(normSq);
        if (norm > 0.0) {
            for (int j = 0; j < vector.length; j++) {
                vector[j] /= (float) norm;
            }
        }
        return vector;
    }

    public List<Match> search(
            String query,
            List<Document> documents,
            Consumer<String> progress,
            BooleanSupplier cancelled
    ) throws Exception {
        List<float[]> queryVectors = embed(query);
        List<Match> results = new ArrayList<>();
        Set<String> activeIds = new HashSet<>();
        int processed = 0;

        for (Document doc : documents) {
            if (cancelled.getAsBoolean()) {
                return List.of();
            }
            activeIds.add(doc.id());
            Cached entry = getOrComputeCached(doc, ++processed, documents.size(), progress);
            double bestScore = bestSimilarity(queryVectors, entry.vectors());
            results.add(new Match(doc.id(), bestScore));
        }

        cache.keySet().retainAll(activeIds);
        return results.stream()
                .sorted(Comparator.comparingDouble(Match::score).reversed())
                .toList();
    }

    private Cached getOrComputeCached(Document doc, int index, int total, Consumer<String> progress) throws Exception {
        Cached existing = cache.get(doc.id());
        if (existing == null || !existing.text().equals(doc.text())) {
            if (progress != null) {
                progress.accept("Индексирование заметок: " + index + " / " + total);
            }
            Cached computed = new Cached(doc.text(), embed(doc.text()));
            cache.put(doc.id(), computed);
            return computed;
        }
        return existing;
    }

    private static double bestSimilarity(List<float[]> queryVectors, List<float[]> docVectors) {
        double best = -1.0;
        for (float[] qVec : queryVectors) {
            for (float[] dVec : docVectors) {
                best = Math.max(best, cosine(qVec, dVec));
            }
        }
        return best;
    }

    public static double cosine(float[] a, float[] b) {
        double dot = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
        }
        return Math.max(-1.0, Math.min(1.0, dot));
    }

    @Override
    public void close() throws Exception {
        tokenizer.close();
        session.close();
    }
}