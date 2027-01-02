// Reverse syllable trie. Each path retains its physical syllable spans.
// Incomplete endings are terminal alternatives, never cached as closed prefixes.
#include <jni.h>
#include <algorithm>
#include <chrono>
#include <cstring>
#include <cstdint>
#include <memory>
#include <stdexcept>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <vector>
#include <utility>

namespace {
using namespace std;
using U=uint32_t;
using Clock=chrono::steady_clock;

struct Section {
    const U *p;
    size_t n;
};
struct Node {U token,child,word;};
struct Word {U offset,id,first,last; float logp;};
struct Pair {U id; float value;};
static_assert(sizeof(Node)==12 && sizeof(Word)==20 && sizeof(Pair)==8);
struct Model {
    Section lm, ends, classes, lex;
    const float *trans;
    const unsigned char *tags;
    float tag(U id1,U id2) const {
        if(!id1) return trans[classes.p[1]*classes.p[0]+tags[id2]];
        if(id2 && !tags[id2]) return 0;
        return trans[tags[id1]*classes.p[0]+tags[id2]];
    }
    float edge(U w) const {return ((const float*)ends.p)[w];}
    const Node *trie;
    const U *posting,*rows;
    const Pair *pairs;
    const Word *words;
    const char *blob;
    unordered_map<string,U> single;
    U context(const string &text) const {
        auto i=single.find(text);
        return i==single.end()?0:i->second;
    }
    Model(const U *data, size_t size) {
        if (!data || size < 16) throw runtime_error("missing tables");
        size_t off = 16;
        int i = 0;
        for (Section *part : {&lm, &ends, &classes, &lex}) {
            size_t length = data[i++];
            if (off % 4 || length < 20 || length > size - off) throw runtime_error("bad section");
            *part = {data + off / 4, length};
            off += length;
        }
        if (off != size) throw runtime_error("bad size");
        const U *h=lex.p;
        if(h[0]!=0x1439 || lex.n!=20+12ull*(h[1]+1)+4ull*h[2]+20ull*h[3]+h[4])
            throw runtime_error("bad lexicon");
        trie=(const Node*)(h+5);
        posting=(const U*)(trie+h[1]+1);
        words=(const Word*)(posting+h[2]);
        blob=(const char*)(words+h[3]);
        if(lm.n!=12+4ull*lm.p[0]+8ull*lm.p[1]) throw runtime_error("bad pairs");
        U n=classes.p[0];
        if(classes.n!=8+4*n*n+lm.p[0] || ends.n!=4*lm.p[0])
            throw runtime_error("bad priors");
        trans=(const float*)(classes.p+2);
        tags=(const unsigned char*)(trans+n*n);
        for (U i=0;i<h[3];i++)
            if (words[i].id==words[i].first && strlen(text(words+i))==3)
                single.emplace(text(words+i),words[i].id);
        rows=lm.p+2; pairs=(const Pair*)(rows+lm.p[0]+1);
    }
    const char *text(const Word *w) const {return blob+w->offset;}
    const char *py(const Word *w) const {auto s=text(w);return s+strlen(s)+1;}
    U child(U v,U token) const {
        U i=trie[v].child, j=trie[v+1].child;
        while(i<j){U m=(i+j)/2, key=trie[m].token;
            if(key==token) return m;
            if(key<token) i=m+1; else j=m;
        }
        return 0;
    }
    float assoc(U a,U b) const {
        U i=rows[a], j=rows[a+1];
        while(i<j){U m=(i+j)/2, key=pairs[m].id;
            if(key==b) return pairs[m].value;
            if(key<b) i=m+1; else j=m;
        }
        return 0;
    }
};
struct Config {
    static constexpr int maxKeys=56; // Composition.MAX_SENTENCE_KEYS
    static constexpr U width=32, cap=32;
    static constexpr float lm=.75, mixed=4, single=3, boundary=.24;
    static constexpr float ends=.4, classes=1.8, mixedWord=.7;
};
struct Path {
    const Path *prev=nullptr;
    const Word *w=nullptr;
    float score=0, rank=0;
    U mode=0;
    // Three bits per syllable of this dictionary word in reading order.
    // 0 = initial, 1..6 = complete spelling, 7 = open final.
    uint64_t shape=0;
};
struct Arc {U start,token,node;};

struct Search {
    const Model &m;

    U left=0,right=0;
    string keys;
    vector<vector<Arc>> graph;
    vector<vector<Path>> beams;
    vector<Path> pool;

    unordered_map<string,vector<U>> completions;
    explicit Search(const Model &model):m(model){
        reset(Config::maxKeys);
        for(U i=m.trie[0].child;i<m.trie[1].child;++i) {
            string code=to_string(m.trie[i].token);
            // The high 1 is the full-spelling token discriminator.
            for(size_t len=2;len+1<code.size();++len)
                completions[code.substr(1,len)].push_back(i);
        }
    }
    void reset(size_t n) {
        keys.clear(); beams.clear(); graph.clear();
        beams.resize(n+1); graph.resize(n+1);
        beams[0].push_back(Path{});
    }
    // One incoming arc for every complete T9 spelling ending here, plus
    // its independent one-key initial. Homophones share the same arc.
    void expand() {
        U end=keys.size(), v=0, place=1;
        auto add=[&](U pos,U tok){
            if(U node=m.child(0,tok)) graph[end].push_back({pos,tok,node});
        };
        add(end-1,keys.back()-'0');
        for(U i=end; i>0 && end-i<6;){
            v+=(keys[--i]-'0')*place; place*=10;
            add(i,v+place);
        }
    }
    // Intersect backward edges with the compiled word trie. Only entries
    // sharing identical syllable boundaries and F/I mask compete for cap.
    void walk(U pos,U node,U len,U init,uint64_t shape,bool open=false) {
        U first=m.trie[node].word, stop=min(m.trie[node+1].word,first+(open?4u:Config::cap));
        U mode=(init?1u:0u)|(len>init?2u:0u);
        for(U wi=first;wi<stop;wi++){
            const Word *w=m.words+m.posting[wi];
            float base=w->logp;
            float edge=Config::ends*m.edge(w->id);
            float end=Config::classes*.62f*m.tag(w->id,0)-edge;
            if(!pos) {
                base+=edge+Config::classes*.55f*m.tag(0,w->id);
                if(left) base+=Config::lm*m.assoc(left,w->first);
            }
            if(right) end+=Config::lm*m.assoc(w->last,right);
            U count=0;
            for(const auto &p:beams[pos]){
                if(open && ++count>4) break;
                U next=p.mode|mode;
                float s=p.score+base;
                if(next==3 && p.mode!=3) s-=Config::mixed;
                if(p.w){
                    float b=m.assoc(p.w->id,w->id);
                    if(b==0 && (p.w->id!=p.w->last || w->id!=w->first))
                        b=Config::boundary*m.assoc(p.w->last,w->first);
                    s+=Config::lm*b;
                }
                if(pos) s+=Config::classes*m.tag(p.w->id,w->id);
                float rank=s+end;
                if(!pos && len>1) rank+=Config::single+(mode==3?Config::mixedWord*Config::mixed:0);
                pool.push_back({&p,w,s,rank-(open?1.25f:0.f),next|(open?4u:0u),shape});
            }
        }
        if(m.trie[node].child==m.trie[node+1].child) return;
        for(const auto &a:graph[pos]) if(U child=m.child(node,a.token)){
            U bit=a.token<10;
            walk(a.start,child,len+1,init+bit,(shape<<3)|(bit?0:pos-a.start),open);
        }
    }
    void render(const Path &p, string &text, string *reading=nullptr) const {
        if (p.prev->w) {
            render(*p.prev, text, reading);
            if (reading) *reading += '|';  // boundary between dictionary entries
        }
        text += m.text(p.w);
        if (reading) *reading += m.py(p.w);
    }
    void spans(const Path &p,string &out) const {
        if(p.prev->w) spans(*p.prev,out);
        uint64_t code=p.shape;
        for(size_t i=0;i<strlen(m.text(p.w))/3;i++,code>>=3)
            out+=char('0'+(code&7));
    }
    void push(char key) {
        keys+=key;
        expand(); pool.clear();
        for(auto &a:graph[keys.size()]){
            U bit=a.token<10;
            walk(a.start,a.node,1,bit,bit?0:keys.size()-a.start);
        }
        auto &beam=beams[keys.size()];
        auto worse=[](const Path&a,const Path&b){return a.rank<b.rank;};
        make_heap(pool.begin(),pool.end(),worse);
        unordered_set<string> seen;
        // Preserve the ordinary top paths, plus distinct cut/mode signatures.
        unordered_set<string> cuts;
        U inspected=0;
        while(!pool.empty() && beam.size()<Config::width+4 && inspected++<160){
            pop_heap(pool.begin(),pool.end(),worse);
            Path p=pool.back();pool.pop_back();
            string text; render(p,text);
            if(!seen.insert(std::move(text)).second) continue;
            string shape; spans(p,shape);
            if(!cuts.insert(std::move(shape)).second && beam.size()>=Config::width) continue;
            beam.push_back(p);
        }
        if(beam.empty()) throw runtime_error("no path");
    }

    // Earlier beams own all Path::prev targets. Invalidate the suffix only,
    // never resize a referenced prefix (including after a backspace).
    vector<string> lookup(const string &code) {
        size_t common=0;
        while(common<keys.size() && common<code.size() && keys[common]==code[common]) ++common;
        while(keys.size()>common) {
            beams[keys.size()].clear();
            graph[keys.size()].clear();
            keys.pop_back();
        }
        auto deadline=Clock::now()+chrono::milliseconds(60);
        for(size_t i=common;i<code.size();++i) {
            push(code[i]);
            if(Clock::now()>deadline) return {};
        }
        const auto &finals=beams[code.size()];
        vector<string> result;
        // Recompute the terminal competition, even on a prefix cache hit.
        // Open syllables consume the typed prefix only. A one-key prefix
        // shares the initial arc and has both interpretations in SplitBeam.
        pool.clear();
        for(size_t n=2;n<=5 && n<code.size();++n) {
            auto it=completions.find(code.substr(code.size()-n));
            if(it==completions.end()) continue;
            for(U node:it->second) walk(code.size()-n,node,1,0,7,true);
        }
        auto better=[](const Path &a,const Path &b){return a.rank>b.rank;};
        size_t take=min<size_t>(8,pool.size());
        partial_sort(pool.begin(),pool.begin()+take,pool.end(),better);
        pool.resize(take);
        pool.insert(pool.end(),finals.begin(),finals.end());
        stable_sort(pool.begin(),pool.end(),better);
        unordered_set<string> cuts;
        U flexible=0, full=0;
        for(const Path &p:pool) {
            string text,reading;
            render(p,text,&reading);
            if(text.size()<5*3) continue;
            if(p.mode==2 && finals.front().mode==2) {
                if(full++<Config::width) result.push_back(text+'\t'+reading);
            } else {
                string shape; spans(p,shape);
                if(flexible>=8 || !cuts.insert(shape).second) continue;
                ++flexible;
                result.push_back(text+'\t'+reading+'\t'+shape);
            }
        }
        return result;
    }
};

// Java serializes all calls and keeps the direct buffer alive until release.
unique_ptr<Model> model;
unique_ptr<Search> searcher;
} // namespace

extern "C" JNIEXPORT void JNICALL
Java_app_jiugong_ime_BeamSearch_reset(JNIEnv *, jclass, jboolean release) {
    searcher.reset();
    if(release) model.reset();
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_app_jiugong_ime_BeamSearch_decode(JNIEnv *env, jclass, jobject data, jstring code, jstring before, jstring after) {
    try {
        if(!model) {
            auto size=env->GetDirectBufferCapacity(data);
            if(size<16) return nullptr;
            model.reset(new Model(static_cast<const U*>(env->GetDirectBufferAddress(data)),size));
        }
        if(!searcher) searcher.reset(new Search(*model));
        jsize n=env->GetStringLength(code);
        if(n<14 || n>Config::maxKeys) return nullptr;
        char raw[Config::maxKeys*3+1]={};
        env->GetStringUTFRegion(code,0,n,raw);
        string keys(raw,n);
        if(keys.find_first_not_of("23456789")!=string::npos) return nullptr;
        auto adjacent=[&](jstring s,bool last) -> U {
            jsize len=s?env->GetStringLength(s):0;
            if(!len) return 0;
            char ch[4]={};
            env->GetStringUTFRegion(s,last?len-1:0,1,ch);
            return model->context(ch);
        };
        U left=adjacent(before,true),right=adjacent(after,false);
        if(left!=searcher->left || right!=searcher->right) {
            searcher->reset(Config::maxKeys);
            searcher->left=left;
            searcher->right=right;
        }
        auto paths=searcher->lookup(keys);
        if(paths.empty()) return nullptr;
        jclass type=env->FindClass("java/lang/String");
        if(!type) return nullptr;
        auto out=env->NewObjectArray(paths.size(),type,nullptr);
        if(!out) return nullptr;
        for(size_t i=0;i<paths.size();++i) {
            jstring row=env->NewStringUTF(paths[i].c_str());
            if(!row) return nullptr;
            env->SetObjectArrayElement(out,i,row);
            env->DeleteLocalRef(row);
            if(env->ExceptionCheck()) return nullptr;
        }
        return out;
    } catch(...) {
        searcher.reset();
        return nullptr;
    }
}
