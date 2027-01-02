package app.jiugong.ime;

import android.content.SharedPreferences;
import android.os.Handler;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;

public final class Iteration22Test {
    static int passed;
    static final long DAY = 86400000L;
    static long now = 20000 * DAY;
    static WordFrequency data;
    static SharedPreferences settings;
    static Path root;
    static void verify(boolean yes, String label) {
        if (!yes) throw new AssertionError(label);
        System.out.println("PASS 第22轮 "+label);
        passed++;
    }
    static void type(String digits) {
        for (char d : digits.toCharArray()) tap(String.valueOf(d));
    }
    static void finish() { now+=4000; if (Handler.pending != null) Handler.pending.run(); }
    static void erase() {
        if (Keyboard.suggestions.length>0) tap("退格");
        tap("退格");
    }
    static Composition blank() {
        fresh(); tap("9");
        Composition c = new Composition(EngineWorker.request);
        c.clear();
        fresh();
        return c;
    }
    static void push(Composition c,String digits) {
        for (char d: digits.toCharArray()) if (!c.push(d)) throw new AssertionError(digits);
    }

    static void dynamic(String dir) throws Exception {
        Composition c = blank();
        data.clearMemory();
        verify(data.nodeCount()==0 && data.edgeCount()==0,"组合图为空");
        if (!Rime.open(dir,true)) throw new AssertionError("Rime");
        String keys="96646484267426498926782426744624342674844";
        String last="";
        int changed=0;
        long[] ns=new long[keys.length()];
        for (int n=0;n<keys.length();n++) {
            long start=System.nanoTime();
            c.push(keys.charAt(n));
            if (c.display().isEmpty()) throw new AssertionError("loading "+n);
            String[] raw=c.filterCandidates(Rime.lookup(c.decoderInput()));
            ExpandedCandidates more=ExpandedCandidates.supplement(c,raw,Rime::lookup);
            BeamSearch.supplement(c,more,()->ime.getAssets().open("beam.bin"));
            String[] folded=c.resolveCandidates(raw,more);
            ExpandedCandidates display=BeamSearch.project(c,folded,more,more,Collections.emptySet());
            String[] words=BeamSearch.merge(folded,display,Collections.emptyList(),null);
            NeuralRank request=NeuralRank.select(c,words,display,Collections.emptyList(),null);
            if (request!=null) words=request.promote(words,NeuralRank.score(request,()->ime.getAssets().open(NeuralRank.ASSET)));
            c.publish(words,display,w->null,w->c.consumptionEnd(w,display));
            ns[n]=System.nanoTime()-start;
            String edit=c.display(words,display);
            SplitBeam h=words.length==0?null:c.hypothesis(words[0]);
            if (h==null || !h.text.equals(words[0]) || !edit.equals(h.editable) || h.preview.isEmpty()
                    || !h.preview.equals(c.preview(words,display,edit)) || h.consumed>n+1)
                throw new AssertionError("projection "+n+" "+edit);
            if (!edit.startsWith(last)) {
                if (changed==0) System.out.println("Resplit "+keys.substring(0,n+1)+" "+last+" -> "+edit);
                changed++;
            }
            last=edit;
        }
        Arrays.sort(ns);
        System.out.println("Cold JNI steps="+ns.length+" changes="+changed+" p95_ms="+ns[(int)Math.ceil(ns.length*.95)-1]/1e6);
        verify(changed>0,"未记录长句逐键重新切分，加载不空，预览与首选路径一致");
        c.clear(); push(c,"644");
        List<SplitBeam> variants=SplitBeam.paths(c,"你好","ni'hao",3);
        verify(variants.stream().anyMatch(h->h.parts[1].mode==SplitBeam.Mode.INITIAL)
                && variants.stream().anyMatch(h->h.parts[1].mode==SplitBeam.Mode.OPEN),"同码简拼和开放尾音分签名留束");
        push(c,"26");
        SplitBeam full=SplitBeam.paths(c,"你好","ni'hao",5).get(0);
        verify(full.parts[0].mode==SplitBeam.Mode.FULL && full.parts[1].start==2
                && full.parts[1].end==5,"混拼追加后重新变成全拼");
        c.publish(new String[]{"你好","米好"},null,w->null,w->5);
        verify(c.hypothesis("米好").preview.equals("mi'hao") && c.hypothesis("你好").preview.equals("ni'hao"),
                "同数字其他候选保留独立读音");
        verify(c.lock("ni") && !Arrays.asList(c.filterCandidates(new String[]{"米好","你好"})).contains("米好"),
                "锁音约束精确读音");
        c.push('6');
        verify(c.input().equals("ni'4266") && c.lockedCount()==1,"锁区外追加不自动锁定");
        c.backspace();
        verify(c.input().equals("ni'426") && c.lockedCount()==1,"锁区外新增数字可回删而不动原锁");
        c.push('6');
        c.consumeTo(1);
        verify(c.lockedCount()==0 && c.input().equals("44266") && c.hypothesis("你好")==null,"选词跨切点清除旧音节和候选");
        c.clear(); push(c,"64"); c.lock("ni"); c.backspace();
        verify(c.lockedCount()==0 && c.input().equals("64"),"退格触及锁区先解锁");
        fresh(); type("64"); EngineWorker.Result stale=EngineWorker.pending;
        tap("4"); stale.show(new String[]{"你"},null);
        verify(Keyboard.shown.length==0 && !Keyboard.display.isEmpty(),"旧回调不能覆盖新按键");
        EngineWorker.deliver("你好");
        verify("你好".equals(Keyboard.shown[0]) && "ni'hao".equals(Keyboard.pronunciation),"异步首选和拼音一起发布");
        Rime.closeSession();
    }

    static void context() throws Exception {
        Composition c=blank(); push(c,"5426242");
        Associations table=new Associations(ime.getAssets().open("associations.tsv"));
        String[][] cases={{"医院","检查","检察"},{"会议","纪要","既要"},{"新闻","报道","报到"},
                {"学习","成绩","乘机"},{"快递","公司","公私"},{"天气","预报","预抱"}};
        for (int window:new int[]{32,64,128}) {
            int hits=0, samples=0;
            long[] times=new long[cases.length*6*20];
            int reads=0;
            for (int round=0;round<20;round++) for (String[] pair:cases)
                for (int gap:new int[]{0,8,24,40,56,88}) {
                    ime.text.setLength(0); ime.text.append(pair[0]).append("甲".repeat(gap));
                    long begin=System.nanoTime();
                    CursorContext.read(c,ime.getCurrentInputConnection(),true,window);
                    String[] ranked=CursorContext.rank(c.before,c.after,table,new String[]{pair[2],pair[1]},0);
                    times[reads++]=System.nanoTime()-begin;
                    if (round==0) { samples++; if (ranked[0].equals(pair[1])) hits++; }
                }
            Arrays.sort(times);
            System.out.println("Window "+window+" top="+hits+"/"+samples+" p95_us="+times[(int)Math.ceil(.95*reads)-1]/1e3);
            verify(hits>0 && c.before.length()<=window,"窗口 "+window+" 真实词表构造同音候选");
        }
        String[] words={"检察","检查"};
        verify(CursorContext.rank("医院","",table,words,0)[0].equals("检查")
                && CursorContext.rank("医院","",table,words,1)==words,"医院消歧检查与检察，保护段不动");
        verify(CursorContext.rank("","结果",table,words,0)[0].equals("检查"),"光标右侧结果辅助检查");
        ime.noContext=true; CursorContext.read(c,ime.getCurrentInputConnection(),true,64);
        verify(c.before.isEmpty() && c.after.isEmpty(),"空响应清空降级");
        ime.noContext=false; ime.unsupportedContext=true;
        CursorContext.read(c,ime.getCurrentInputConnection(),true,64);
        verify(c.before.isEmpty(),"不支持光标读取正常降级"); ime.unsupportedContext=false;
        fresh(); ime.text.append("医院结果"); ime.trailing=2; type("5426242");
        verify(EngineWorker.request.before.equals("医院") && EngineWorker.request.after.equals("结果"),"服务快照传递左右文");
        EngineWorker.deliver("检","检查","检察");
        fresh(); tap("5");
        verify(EngineWorker.request.before.isEmpty() && EngineWorker.request.after.isEmpty(),"切框不沿用窗口");
        fresh();
        PersonalMemory graph=new PersonalMemory();
        PersonalMemory.Block a=new PersonalMemory.Block(List.of("医院\tyi yuan"));
        PersonalMemory.Block b=new PersonalMemory.Block(List.of("检查\tjian cha"));
        graph.record(null,a,20000);
        graph.record(a,b,20000);
        graph.record(b,new PersonalMemory.Block(List.of("结果\tjie guo")),20000);
        verify(graph.search("5426242543486",20000,"医院","").get(0).score>graph.search("5426242543486",20000).get(0).score,
                "光标上文在组合边剪枝之前计分");
    }

    static EditFeedback edits() { return data.snapshot(true,5,1).memory.edits; }
    static void feedback() throws Exception {
        fresh(); data.clear(); InputSettings.RESTORE_PINYIN.save(settings,false);
        type("744"); EngineWorker.deliver("是","时"); tap("空格"); erase();
        verify(edits().evidence("744","是","",data.day())>0,"首选回删形成负证据");
        type("744"); EngineWorker.deliver("是","时"); tap("词/时"); finish();
        EditFeedback evidence=edits();
        double value=evidence.evidence("744","是","时",data.day());
        verify(value>0 && value<1 && evidence.evidence("744","是","",data.day())==0,"同音替换成对且不重复惩罚");
        verify(evidence.evidence("744","是","时",data.day()+14)<value
                && evidence.evidence("744","是","时",data.day()+90)==0,"平滑衰减和第九十天失效");
        BackupStore store=new BackupStore(ime.getNoBackupFilesDir(),ime.getSharedPreferences("candidates",0),
                settings,ime.getSharedPreferences("phrases",0),ime.getSharedPreferences("clips",0),"0.1.89");
        PersonalWords.Readings table=new PersonalWords.Readings(ime.getAssets().open("rime/spellings.tsv"),
                ime.getAssets().open("character-readings.tsv"));
        BackupData snapshot=store.snapshot(false);
        new BackupOptions().apply(snapshot);
        File file=root.resolve("pairs.jg").toFile();
        try (FileOutputStream stream = new FileOutputStream(file)) {
            BackupFile.write(stream,snapshot,null,now,"0.1.89");
        }
        WordFrequency.Snapshot restored=BackupFile.read(file,null,table).evolution;
        verify(restored.memory.edits.evidence("744","是","时",restored.day)==value,"默认导出导入含同音纠错对");
        data.forgetWord("时");
        verify(edits().size()==0,"忘记改后词级联清对");
        data.replaceSync(restored); data.forgetWord("是");
        verify(edits().size()==0,"忘记被改词级联清对");
        fresh(); data.clear(); type("64426"); EngineWorker.deliver("你好","你"); tap("空格"); erase();
        verify(edits().evidence("426","好","",data.day())>0 && !edits().contains("你好"),"部分回删只惩罚尾音");
        data.replaceSync(data.snapshot(true,5,1));
        WordFrequency disk=new WordFrequency(ime.getNoBackupFilesDir(),()->now);
        verify(disk.feedbackScores("426").get("好")<0,"只有删除证据时也可重启读取");
        data.clearFeedback(); verify(edits().size()==0,"单独清空反馈");
        fresh(); type("64"); EngineWorker.deliver("你","米"); tap("空格"); erase();
        type("744"); EngineWorker.deliver("是","时"); tap("词/时"); finish();
        verify(edits().size()==0 && data.tier("64","你")==0,"原位改写异码撤销临时负例");
        fresh(); type("64"); EngineWorker.deliver("你","米"); tap("词/你"); erase();
        type("64"); EngineWorker.deliver("你","米"); tap("词/米"); finish();
        verify(edits().size()==0 && data.tier("64","你")==0,"同数字不同音不形成纠错对");
        data.clear(); InputSettings.RESTORE_PINYIN.save(settings,true);
        fresh(); type("746946"); EngineWorker.deliver("拼音","拼因"); tap("空格"); erase();
        EngineWorker.deliver("拼音","拼因"); tap("词/拼因"); finish();
        verify(edits().evidence("746946","拼音","拼因",data.day())>0,"恢复拼音后改选也只记一对");
        data.clear(); InputSettings.RESTORE_PINYIN.save(settings,false);
        fresh(); ime.text.append("普通"); tap("退格"); verify(edits().size()==0,"普通删除不采集");
        fresh(); type("744"); EngineWorker.deliver("是","时"); tap("空格"); now+=3501; erase();
        verify(edits().size()==0,"超时不采集");
        fresh(); type("744"); EngineWorker.deliver("是","时"); tap("空格");
        ime.onUpdateSelection(1,1,0,0,-1,-1); ime.onUpdateSelection(0,0,1,1,-1,-1); erase();
        verify(edits().size()==0,"光标跳转后回到原位也不采集");
        fresh(); type("744"); EngineWorker.deliver("是","时"); tap("置顶/是","空格"); erase();
        verify(edits().size()==0,"置顶不惩罚");
        fresh(); type("744"); EngineWorker.deliver("是","时"); tap("置顶/是");
        data.clear();
    }

    static void ordinary() {
        fresh();
        android.view.inputmethod.EditorInfo e = new android.view.inputmethod.EditorInfo();
        e.packageName="app.local.notes"; e.inputType=TYPE_CLASS_TEXT;
        ime.onStartInput(e,false); ime.onStartInputView(e,false); ime.onWindowShown();
    }
    static void exposure() throws Exception {
        InputTrace trace=new InputTrace(root.resolve("trace").toFile(),()->now);
        InputTrace.install(trace);
        try {
            ordinary(); type("744"); EngineWorker.deliver("是","时","事");
            Keyboard.dispatch.exposed(false,false,new int[]{1,2},new String[]{"是","时"});
            tap("空格"); finish();
            ordinary(); type("744"); EngineWorker.deliver("是","时","事");
            Keyboard.dispatch.exposed(false,false,new int[]{1,2},new String[]{"是","时"});
            Keyboard.dispatch.exposed(true,true,new int[]{2,3},new String[]{"时","事"});
            tap("词/事"); finish();
            File file=root.resolve("trace.txt").toFile();
            trace.flush(5000); trace.export(file,true);
            String text=Files.readString(file.toPath());
            verify(text.contains("|exposure|") && text.contains("|1=是|2=时") && text.contains("|2=时|3=事")
                    && text.contains("|space|是") && text.contains("|tap|事") && text.contains("|shadow|"),
                    "流水实显文字位次翻页和选法、影子名次");
            trace.clear(); data.clear();
            int reads=ime.prefixReads, right=ime.suffixReads;
            for (int type : new int[]{TYPE_CLASS_NUMBER,TYPE_CLASS_PHONE,TYPE_CLASS_TEXT|TYPE_TEXT_VARIATION_PASSWORD}) {
                start(type); tap("2","3");
                Keyboard.dispatch.exposed(false,false,new int[]{1},new String[]{"不应写入"});
            }
            trace.flush(5000);
            File direct=root.resolve("direct.txt").toFile();
            trace.export(direct,true);
            verify(reads==ime.prefixReads && right==ime.suffixReads && edits().size()==0 && data.size()==0
                    && !Files.readString(direct.toPath()).contains("D|"),"直输数字电话密码零窗口读取、零记录");
        } finally { trace.close(); InputTrace.install(null); }
        SharedPreferences p = new SharedPreferences();
        String[] words={"甲","乙","丙"};
        int[] features={0,2,0};
        Calibration c=new Calibration(p,words,0,features);
        c.expose(new String[]{"甲","乙"},false);
        verify(c.pick("丙","tap")==null && c.pick("甲","space").strength==1,"未曝光不作标签、空格弱正例");
        c.expose(new String[]{"乙","丙"},true);
        verify(c.pick("乙","expanded").strength==4 && c.pick("乙","expanded").fit==1,"翻页强正例与成对特征");
        int gain=0;
        for (int i=0;i<200;i++) {
            c=new Calibration(p,words,0,features);
            c.expose(new String[]{"甲","乙"},false);
            Calibration.Trial trial=c.pick("乙","tap");
            if (trial.training!=(i<100) || c.display()!=words || Calibration.qualified(p)) throw new AssertionError("gate "+i);
            if (!trial.training) gain+=trial.oldRank-trial.newRank;
            trial.settle(false);
        }
        verify(gain==100 && Calibration.qualified(p) && !InputSettings.CALIBRATED.read(p),
                "构造时间留出 100 调参 100 验证净提升 100，默认仍关闭");
        InputSettings.CALIBRATED.save(p,true);
        verify(new Calibration(p,words,0,features).display()[0].equals("乙")
                && new Calibration(p,words,1,features).display()[0].equals("甲"),"达标启用仍守硬保护");
        Calibration.reset(p);
        verify(new Calibration(p,words,0,features).display()==words && !Calibration.qualified(p),"清空回滚排序和门槛");
        for (int i=0;i<200;i++) {
            c=new Calibration(p,words,0,features);
            c.expose(new String[]{"甲","乙"},false);
            c.pick("乙","tap").settle(i>=100);
        }
        verify(!Calibration.qualified(p),"立即纠错标签阻止错误权重启用");
    }

    static void uiAndClipboard() throws Exception {
        InputTrace trace=new InputTrace(root.resolve("ui").toFile(),()->now);
        DiagnosticLog logs=new DiagnosticLog(root.resolve("marks").toFile(),new SharedPreferences(),
                "0.1.89","test","local",()->now,()->now);
        LogBridge.set(logs);
        InputTrace.install(trace);
        try {
            ordinary();
            ime.text.append("绝不写入界面快照");
            ime.onWindowHidden();
            int reads=ime.clipboard.reads;
            ime.clipboard.clip=android.content.ClipData.multi(new StringBuilder("Muse 富文本回复"),null,"第二项");
            ime.clipboard.clip.getDescription().setTimestamp(System.currentTimeMillis()+1000);
            verify(ime.clipboard.listener==null && reads==ime.clipboard.reads,"隐藏不读不监听");
            ime.onWindowShown(); tap("剪贴板");
            verify(Keyboard.panel.size()>=2 && Keyboard.panel.text(0).equals("Muse 富文本回复")
                    && Keyboard.panel.text(1).equals("第二项"),"重开键盘补收多项带格式文本，跳过无文本项");
            ordinary();
            ime.clipboard.clip=android.content.ClipData.newPlainText(null,"立即打开面板的回复");
            ime.clipboard.clip.getDescription().setTimestamp(System.currentTimeMillis()+2000);
            tap("剪贴板");
            verify(Keyboard.panel.text(0).equals("立即打开面板的回复"),"无回调时打开面板也先补收");
            long stamp=ime.clipboard.clip.getDescription().getTimestamp();
            tap("剪贴板");
            ime.clipboard.clip=android.content.ClipData.newPlainText(null,"同毫秒的第二条");
            ime.clipboard.clip.getDescription().setTimestamp(stamp);
            tap("剪贴板");
            verify(Keyboard.panel.text(0).equals("同毫秒的第二条"),"无回调同毫秒不同文字不能误去重");
            ime.clipboard.copy("验证码 016024",true);
            verify(Keyboard.panel.label(0).contains("016024"),"敏感标记验证码显示原文");
            ime.clipboard.copy("超".repeat(10001),false);
            verify(Keyboard.panel.text(0).equals("验证码 016024"),"超长文字拒收");
            ime.clipboard.setPrimaryClip(android.content.ClipData.multi((CharSequence)null));
            verify(Keyboard.panel.text(0).equals("验证码 016024"),"无文字的 URI 或 Intent 不强转");
            for (int variant : new int[]{TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,TYPE_TEXT_VARIATION_URI,
                    TYPE_TEXT_VARIATION_EMAIL_ADDRESS,TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,0}) {
                android.view.inputmethod.EditorInfo e=new android.view.inputmethod.EditorInfo();
                e.inputType=TYPE_CLASS_TEXT|variant;
                e.packageName="app.local.notes";
                if (variant==0) e.imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
                ime.onStartInput(e,false); ime.onStartInputView(e,false); ime.onWindowShown();
                String reply="Muse 回复 "+variant;
                ime.clipboard.copy(reply,false);
                LocalTexts.History saved=new LocalTexts.History(ime.getSharedPreferences(LocalTexts.CLIPS,0));
                verify(ime.clipboard.listener!=null && saved.text(0).equals(reply),"不允许学习的普通文字框仍收复制 "+variant);
                ordinary(); tap("剪贴板");
                verify(Keyboard.panel.text(0).equals(reply),"下一普通面板显示已收原文 "+variant);
            }
            for (int type : new int[]{TYPE_CLASS_NUMBER,TYPE_CLASS_DATETIME,TYPE_CLASS_PHONE,
                    TYPE_CLASS_TEXT|TYPE_TEXT_VARIATION_PASSWORD}) {
                start(type);
                int count=ime.clipboard.reads;
                ime.clipboard.copy("直输不可收",false);
                verify(ime.clipboard.listener==null && count==ime.clipboard.reads,"直输无读取或监听 "+type);
                ordinary(); tap("剪贴板");
                verify(!Keyboard.panel.text(0).equals("直输不可收"),"切普通框后不补收直输内容 "+type);
            }
            for (int category : new int[]{1,2}) {
                trace.clear(); now+=2000; ordinary();
                if (category==2) {
                    android.view.inputmethod.EditorInfo term=new android.view.inputmethod.EditorInfo();
                    term.inputType=TYPE_NULL; term.packageName="com.termux";
                    ime.onStartInput(term,false); ime.onStartInputView(term,false); ime.onWindowShown();
                }
                ime.text.append("绝不写入界面快照");
                tap("菜单","标记问题");
                trace.flush(5000);
                File out=root.resolve("marked-"+category+".txt").toFile();
                trace.exportMarked(out,true);
                String lines=Files.readString(out.toPath());
                verify(lines.contains("|problem_mark|1|"+category+"|1|48|54|54|54|54|264|0|0|"+(category==2?2:6))
                        && !lines.contains("绝不写入") && !lines.contains("016024")
                        && (category==1 || !lines.contains("D|")),"标记片段导出界面数值，无编辑框或剪贴板内容 类别"+category);
            }
        } finally { InputTrace.install(null); LogBridge.set(null); trace.close(); logs.close(); }
    }

    static void promotion() throws Exception {
        data.clear(); ordinary();
        InputSettings.Size gate=InputSettings.PROMOTE_WORD;
        verify(gate.read(settings)==2 && gate.min==1 && gate.max==5,"词表门槛默认2且范围1–5");
        String word="米稿", reading="mi gao", digits="64426";
        for(int i=0; i<2; i++) {
            ordinary(); type(digits); EngineWorker.deliver("米","你"); tap("词/米");
            EngineWorker.deliver("稿","高"); tap("词/稿"); finish();
            verify(data.promoted().containsKey(word)==(i==1),"分段新词确认后晋升 第"+(i+1)+"次");
            ordinary(); type(digits); EngineWorker.deliver("你好","米");
            verify(Keyboard.shown[0].equals(word) && Collections.frequency(Arrays.asList(Keyboard.shown),word)==1,
                    "初次学习即排第一且晋升不重复 "+i);
        }
        gate.save(settings,5);
        verify(data.promoted().containsKey(word),"提高门槛不撤销既有晋升");
        data.replaceSync(data.snapshot(true,5,1));
        WordFrequency disk=new WordFrequency(ime.getNoBackupFilesDir(),()->now);
        verify(reading.equals(disk.vocabulary(digits).get(word)),"中性词表重启后按读音召回");
        BackupStore store=new BackupStore(ime.getNoBackupFilesDir(),ime.getSharedPreferences("candidates",0),
                settings,ime.getSharedPreferences("phrases",0),ime.getSharedPreferences("clips",0),"0.1.89");
        BackupData backup=store.snapshot(false);
        File file=root.resolve("words.jg").toFile();
        try(FileOutputStream out=new FileOutputStream(file)) { BackupFile.write(out,backup,null,now,"0.1.89"); }
        PersonalWords.Readings table=new PersonalWords.Readings(ime.getAssets().open("rime/spellings.tsv"),
                ime.getAssets().open("character-readings.tsv"));
        BackupData saved=BackupFile.read(file,null,table);
        verify(reading.equals(saved.evolution.memory.promoted.get(word)),"备份恢复固化词表");
        data.removePromoted(word);
        verify(data.promoted().isEmpty() && data.hasLearning(word),"列表删除保留独立学习");
        data.promoteWord(word,reading,5);
        verify(data.promoted().isEmpty(),"未满五次不晋升");
        for(int i=0;i<3;i++) data.learnSelection(word+"\t"+digits,null,1,true,null,null,1);
        data.promoteWord(word,reading,5);
        verify(data.promoted().containsKey(word),"五次门槛达标");
        data.forgetWord(word);
        verify(data.promoted().isEmpty() && !data.hasLearning(word),"忘记级联移出固化词");
        gate.save(settings,1);
        ordinary(); type("64426"); EngineWorker.deliver("你好","你"); tap("词/你好"); finish();
        verify(data.promoted().isEmpty(),"内置已有词不晋升");
        ordinary(); type("64426"); EngineWorker.deliver("米"); tap("词/米");
        EngineWorker.deliver("稿"); tap("词/稿"); finish();
        verify(data.promoted().containsKey(word),"修改为一次后对后续学习生效");
        data.clearMemory();
        verify(data.promoted().containsKey(word),"清组合图保留固化词");
        data.clear();
        data.learnSelection(word+"\t"+digits,null,1,true,null,null,1);
        data.correct(digits,word,true);
        data.promoteWord(word,reading,1);
        verify(data.promoted().isEmpty(),"降权词不能晋升");
        data.clear();
        ordinary(); type("6442664426"); EngineWorker.deliver("你好"); tap("词/你好");
        EngineWorker.deliver("你好"); tap("词/你好"); finish();
        verify("你好你好".contentEquals(ime.text) && data.promoted().isEmpty(),"两段多字词拼装整句不晋升");
        data.clear(); ordinary(); type("64426".repeat(4));
        for (int i=0; i<4; i++) {
            EngineWorker.deliver("米"); tap("词/米"); EngineWorker.deliver("稿"); tap("词/稿");
        }
        finish();
        verify(data.promoted().containsKey(word.repeat(4)),"八字逐字造词可按全码次数晋升");
        data.clear(); gate.save(settings,2);
        ordinary(); type(digits); EngineWorker.deliver("米"); tap("词/米");
        EngineWorker.deliver("稿"); tap("词/稿"); finish();
        ordinary(); type(digits); EngineWorker.deliver("你好","米"); tap("空格"); finish();
        verify(word.contentEquals(ime.text) && data.promoted().containsKey(word),"首次分段后第二次直选整词也晋升");
        verify(!PersonalMemory.wordEntry("字","zi") && !PersonalMemory.wordEntry("标。","biao dian")
                && !PersonalMemory.wordEntry("字".repeat(9),"zi ".repeat(8)+"zi")
                && PersonalMemory.wordEntry("字".repeat(8),"zi ".repeat(7)+"zi"),"仅2–8汉字且音节数一致");
        data.clear(); gate.reset(settings);
    }

    public static void main(String[] args) throws Exception {
        root=Files.createTempDirectory(Path.of("build/iter22"),"checks-");
        ime=new JiugongService(()->now);
        ime.onCreate(); ime.onCreateInputView(); fresh();
        settings=ime.getSharedPreferences("settings",0);
        InputSettings.ENGLISH.save(settings,false);
        data=WordFrequency.get(ime.getNoBackupFilesDir());
        dynamic(args[0]); context(); feedback(); exposure(); promotion(); uiAndClipboard();
        System.out.println("Iteration22Test passed="+passed+" failed=0 skipped=0");
    }
}
