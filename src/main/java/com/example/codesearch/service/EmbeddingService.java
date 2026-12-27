package com.example.codesearch.service;

import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.onnx.AbstractInProcessEmbeddingModel;
import dev.langchain4j.model.embedding.onnx.OnnxBertBiEncoder;
import dev.langchain4j.model.embedding.onnx.PoolingMode;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Turns text into vectors with a model that runs inside this process; nothing is sent over the network. */
@Service
public class EmbeddingService {

    // From the langchain4j-embeddings-bge-small-en-v15-q library
    private static final String MODEL = "/bge-small-en-v1.5-q.onnx";
    private static final String TOKENIZER = "/bge-small-en-v1.5-q-tokenizer.json";

    // BGE models are trained to have this in front of queries, but not in front of the indexed text
    private static final String QUERY_PREFIX = "Represent this sentence for searching relevant passages: ";

    private final Model model;

    public EmbeddingService() throws IOException, OrtException {
        // Half of the cores, so that searching and everything else on the computer stay responsive
        int threads = Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
        model = new Model(load(), Executors.newFixedThreadPool(threads,
                Thread.ofPlatform().daemon().name("embedding-", 0).factory()));
    }

    /**
     * The library's ready-made model lets every text use all cores while also embedding one text per core.
     * One thread per text gives the same vectors for about 40% less work.
     */
    private static OnnxBertBiEncoder load() throws IOException, OrtException {
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        try (InputStream modelFile = EmbeddingService.class.getResourceAsStream(MODEL);
             InputStream tokenizer = EmbeddingService.class.getResourceAsStream(TOKENIZER);
             OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(1);
            OrtSession session = environment.createSession(modelFile.readAllBytes(), options);
            return new OnnxBertBiEncoder(environment, session, tokenizer, PoolingMode.CLS);
        }
    }

    public float[] embedQuery(String query) {
        return model.embed(QUERY_PREFIX + query).content().vector();
    }

    /** For a few short texts that someone is waiting for: doesn't queue behind the texts of large files. */
    public List<float[]> embedNow(List<String> texts) {
        return texts.stream().map(text -> model.embed(text).content().vector()).toList();
    }

    public List<float[]> embedAll(List<String> texts) {
        if (texts.isEmpty()) {
            return List.of();
        }
        return model.embedAll(texts.stream().map(TextSegment::from).toList())
                .content().stream().map(Embedding::vector).toList();
    }

    private static final class Model extends AbstractInProcessEmbeddingModel {

        private final OnnxBertBiEncoder encoder;

        Model(OnnxBertBiEncoder encoder, Executor executor) {
            super(executor);
            this.encoder = encoder;
        }

        @Override
        protected OnnxBertBiEncoder model() {
            return encoder;
        }
    }
}
