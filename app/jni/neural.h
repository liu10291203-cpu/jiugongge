#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <stdexcept>
#include <string>
#include <vector>

// chinese-ime-lm format v1, fixed int8 4M release. Prefix states only,
// never a cached selection. Contextual requests bypass the prefix cache.
class NeuralModel {
    static constexpr int D = 192, H = 48, V = 8192, L = 6, T = 64;
    struct Norm { const float *weight, *bias; };
    struct Matrix { const int8_t* rows; const float *scale, *bias; };
    struct Layer { Norm ln1; Matrix qkv, proj; Norm ln2; Matrix fc, out; };
    Layer layers[L];
    Matrix tok;
    Norm last;
    const float* pos;
    #include "lm_layout.inc"

    std::vector<float> params;
    std::vector<int8_t> weights;
    uint16_t ids[65536]{};
    struct KV { float k[D], v[D]; };
    KV cache[L][T];
    float bos[V], logits[V];
    // Memoize the last batch's first branch. Rehydrate all attention layers
    // for exact prefix hits. Siblings still receive their own full forward pass.
    static constexpr int MEMO = 20;
    KV saved[MEMO][L];
    float distributions[MEMO][V];
    int prefix[MEMO], valid = 0;
    bool reusable = false;

    template<int N, class W>
    static float dot(const float* x, const W* w) {
        // Independent sums allow SIMD without fast-math reassociation.
        float sums[16]{};
        for (int i = 0; i < N; i += 16)
            for (int j = 0; j < 16; ++j) sums[j] += x[i+j] * w[i+j];
        for (int n = 8; n; n /= 2)
            for (int j = 0; j < n; ++j) sums[j] += sums[j+n];
        return sums[0];
    }

    template<int N, int M>
    static void linear(const float (&x)[N], Matrix m, float (&y)[M]) {
        for (int i = 0; i < M; ++i)
            y[i] = dot<N>(x, m.rows+i*N)*m.scale[i] + (m.bias ? m.bias[i] : 0.f);
    }

    static void normalize(const float* x, Norm n, float* y) {
        float mean = 0, variance = 0;
        for (int i = 0; i < D; ++i) mean += x[i];
        mean /= D;
        for (int i = 0; i < D; ++i) {
            y[i] = x[i]-mean;
            variance += y[i]*y[i];
        }
        float inverse = 1.f/std::sqrt(variance/D + 1e-5f);
        for (int i = 0; i < D; ++i) y[i] = y[i]*inverse*n.weight[i] + n.bias[i];
    }

    static float softmax(float* a, int n) {
        float peak = *std::max_element(a, a+n);
        float sum = 0;
        for (int i = 0; i < n; ++i) sum += (a[i] = std::exp(a[i]-peak));
        return sum;
    }

    static void attend(KV* history, int t, const float* qkv, float* y) {
        std::copy_n(qkv+D, D, history[t].k);
        std::copy_n(qkv+2*D, D, history[t].v);
        std::fill_n(y, D, 0.f);
        for (int h = 0; h < D; h += H) {
            float a[T];
            for (int j = 0; j <= t; ++j)
                a[j] = dot<H>(qkv+h, history[j].k+h)/std::sqrt(float(H));
            float sum = softmax(a, t+1);
            for (int j = 0; j <= t; ++j) {
                float p = a[j]/sum;
                for (int i = h; i < h+H; ++i) y[i] += p * history[j].v[i];
            }
        }
    }

    void predict(int id, int t, float (&scores)[V]) {
        float x[D], y[D], z[D], qkv[3*D], hidden[4*D];
        for (int i = 0; i < D; ++i)
            x[i] = tok.rows[id*D+i]*tok.scale[id] + pos[t*D+i];
        for (int l = 0; l < L; ++l) {
            const Layer& b = layers[l];
            normalize(x, b.ln1, y);
            linear(y, b.qkv, qkv);
            attend(cache[l], t, qkv, y);
            linear(y, b.proj, z);
            for (int i = 0; i < D; ++i) x[i] += z[i];
            normalize(x, b.ln2, y);
            linear(y, b.fc, hidden);
            for (float& v : hidden) v *= 0.5f*(1.f + std::erf(v/std::sqrt(2.f)));
            linear(hidden, b.out, z);
            for (int i = 0; i < D; ++i) x[i] += z[i];
        }
        normalize(x, last, y);
        linear(y, tok, scores);
        const float peak = *std::max_element(scores, scores+V);
        double sum = 0;
        for (float v : scores) sum += std::exp(v-peak);
        float logZ = peak + float(std::log(sum));
        for (float& v : scores) v -= logZ;
    }

    struct Batch {
        uint16_t token[9][T];
        int length[9];
        float score[9]{};
    };

    // Score siblings before overwriting logits. Each common prefix needs one
    // forward step. DFS only overwrites cache entries deeper than its parent.
    void visit(Batch& batch, int mask, int t, int offset) {
        int next = 0;
        for (int i = 0; i < 9; ++i) if (mask & (1 << i)) {
            batch.score[i] += (t+offset ? logits : bos)[batch.token[i][t]];
            if (batch.length[i] > t+1) next |= 1 << i;
        }
        while (next) {
            int id = batch.token[__builtin_ctz(next)][t], group = 0;
            for (int i = 0; i < 9; ++i)
                if ((next & (1 << i)) && batch.token[i][t] == id) group |= 1 << i;
            if (reusable && (group & 1) && t < MEMO) {
                if (t < valid && prefix[t] == id) {
                    for (int l=0; l<L; l++) cache[l][t+1] = saved[t][l];
                    std::copy_n(distributions[t], V, logits);
                } else {
                    predict(id, t+1, logits);
                    valid = t+1;
                    prefix[t] = id;
                    for (int l=0; l<L; l++) saved[t][l] = cache[l][t+1];
                    std::copy_n(logits, V, distributions[t]);
                }
            } else predict(id, offset+t+1, logits);
            visit(batch, group, t+1, offset);
            next &= ~group;
        }
    }

public:
    NeuralModel(const NeuralModel&) = delete;
    NeuralModel& operator=(const NeuralModel&) = delete;
    // The caller checks the complete file digest before binding fixed offsets.
    NeuralModel(const void* data, size_t size) {
        if (!data || size != bytes) throw std::invalid_argument("4M model size");
        const auto* raw = static_cast<const int8_t*>(data);
        uint64_t header;
        std::memcpy(&header, raw, sizeof(header));
        if (header != start-8) throw std::invalid_argument("4M header");
        params.resize(split/sizeof(float));
        std::memcpy(params.data(), raw+start, split);
        weights.assign(raw+start+split, raw+size);
        bind(params.data(), weights.data());
        for (int i = 3; i < V; ++i) ids[vocabulary[i-3]] = i;
        predict(2, 0, bos);
    }

    // Returns the original zero-based index. Any unusable batch keeps its first.
    void clear() { valid = 0; }
    int best(const std::vector<std::u16string>& words, float* scores = nullptr,
             const std::u16string& context = {}) {
        if (words.empty() || words.size() > 9) return 0;
        Batch batch;
        for (size_t i = 0; i < words.size(); ++i) {
            int n = 0;
            for (char16_t c : words[i]) {
                if (n >= T) return 0;
                batch.token[i][n++] = ids[c] ? ids[c] : 1;
            }
            if (!n) return 0;
            batch.length[i] = n;
        }
        int room = T - *std::max_element(batch.length, batch.length+words.size());
        int n = std::min<int>(room, context.size());
        reusable = !n;
        for (int i=0;i<n;i++) {
            char16_t c = context[context.size()-n+i];
            predict(ids[c] ? ids[c] : 1, i+1, logits);
        }
        visit(batch, (1 << words.size())-1, 0, n);
        int winner = 0;
        for (size_t i = 0; i < words.size(); ++i) {
            batch.score[i] /= batch.length[i];
            if (!std::isfinite(batch.score[i])) return 0;
            if (scores) scores[i] = batch.score[i];
            if (batch.score[i] > batch.score[winner]) winner = int(i);
        }
        return winner;
    }
};
