// Verbindet die App mit Mozillas Übersetzer (Bergamot). Läuft in einem unsichtbaren WebView ohne Netzzugriff.
// Der Ablauf folgt translator-worker.js aus @browsermt/bergamot-translator 0.4.9 (MPL-2.0).
var Module = {};
var engine = {models: {}};

engine.start = (wasm, glue) => new Promise((resolve, reject) => {
    const fallback = {
        int8_prepare_a: 'int8PrepareAFallback',
        int8_prepare_b: 'int8PrepareBFallback',
        int8_prepare_b_from_transposed: 'int8PrepareBFromTransposedFallback',
        int8_prepare_b_from_quantized_transposed: 'int8PrepareBFromQuantizedTransposedFallback',
        int8_prepare_bias: 'int8PrepareBiasFallback',
        int8_multiply_and_add_bias: 'int8MultiplyAndAddBiasFallback',
        int8_select_columns_of_b: 'int8SelectColumnsOfBFallback',
    };
    const gemm = Object.fromEntries(Object.entries(fallback).map(([key, name]) => [key, (...args) => Module['asm'][name](...args)]));
    Module.instantiateWasm = (info, accept) => {
        WebAssembly.instantiate(wasm, {...info, wasm_gemm: gemm}).then(({instance}) => accept(instance)).catch(reject);
        return {};
    };
    Module.onRuntimeInitialized = () => {
        engine.service = new Module.BlockingService({cacheSize: 0});
        resolve('ok');
    };
    Module.print = Module.printErr = () => {};
    Module.onAbort = (reason) => reject(new Error('Abbruch: ' + reason));
    (0, eval)(new TextDecoder().decode(glue));
});

/** Holt eine Datei von der App; BergamotWebView beantwortet die Anfrage auf dem Gerät. */
engine.read = (path) => fetch(path).then((r) => {
    if (!r.ok) throw new Error('Datei fehlt: ' + path);
    return r.arrayBuffer();
});

engine.memory = (buffer, alignment) => {
    const memory = new Module.AlignedMemory(buffer.byteLength, alignment);
    memory.getByteArrayView().set(new Int8Array(buffer));
    return memory;
};

engine.load = (pair, model, shortlist, vocab) => {
    const config = 'beam-size: 1\nnormalize: 1.0\nword-penalty: 0\ncpu-threads: 0\ngemm-precision: int8shiftAlphaAll\nskip-cost: true\n' +
        'alignment: soft\nquiet: true\nquiet-translation: true\nmax-length-break: 128\nmini-batch-words: 1024\nworkspace: 128\nmax-length-factor: 2.0\n';
    const vocabs = new Module.AlignedMemoryList();
    vocabs.push_back(engine.memory(vocab, 64));
    engine.models[pair] = new Module.TranslationModel(config, engine.memory(model, 256), engine.memory(shortlist, 64), vocabs, null);
    return 'ok';
};

/** Übersetzt nacheinander mit den genannten Modellen, zum Beispiel ["es-en", "en-de"]. */
engine.translate = (pairs, text) => {
    const input = new Module.VectorString();
    const options = new Module.VectorResponseOptions();
    input.push_back(text);
    options.push_back({alignment: false, html: false, qualityScores: false});
    const models = pairs.map((pair) => engine.models[pair]);
    const responses = models.length > 1
        ? engine.service.translateViaPivoting(...models, input, options)
        : engine.service.translate(...models, input, options);
    const result = responses.get(0).getTranslatedText();
    input.delete();
    options.delete();
    responses.delete();
    return result;
};
