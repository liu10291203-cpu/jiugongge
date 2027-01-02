package app.jiugong.ime;

import android.view.inputmethod.EditorInfo;
import java.util.Set;
import static android.text.InputType.TYPE_CLASS_TEXT;
import static app.jiugong.ime.AutoEvolveTest.*;
import static app.jiugong.ime.ServiceTest.*;

/** Replay production gestures through the service, with editor notifications independent of edits. */
final class GestureReplay {
    private static int failures;

    private static void expect(boolean ok, String name) {
        if (ok) check(true, "手势回放 " + name);
        else {
            failures++;
            System.out.println("FAIL 手势回放 " + name + " text=" + ime.text + " focus=" + ime.focus()
                    + " raw=" + Keyboard.raw + " staged=" + Keyboard.staged);
        }
    }

    private static void notice(int from, int to) {
        ime.onUpdateSelection(from, from, to, to, -1, -1);
    }

    private static void swipe(boolean undo) {
        DeleteSwipe d = new DeleteSwipe(8, 24, 8);
        d.start(30, 30, 60, 60);
        d.move(31, undo ? 56 : 4);
        tap(d.finish(31, undo ? 78 : -18));
    }

    private static void deletes() {
        reset();
        ime.text.append("甲乙丙丁戊己庚辛壬癸甲乙丙丁戊己庚辛壬癸尾");
        ime.trailing = 1;
        String original = ime.text.toString();
        int before = ime.deletes;
        tap("7","4","4","退格");
        expect(Keyboard.raw.equals("74") && ime.deletes == before, "点删只退末键");
        // The scheduler in ServiceTest checks every requested delay, including the first.
        Keyboard.holdErase();
        boolean pace = Keyboard.raw.equals("7");
        for (int i = 1; i <= 18; i++) {
            now += 72;
            Keyboard.tick();
            pace &= ime.deletes == before + i - 1 && Keyboard.raw.isEmpty();
        }
        Runnable late = Keyboard.next;
        boolean stopped = !Keyboard.repeat.move(Keyboard.repeat,60,30,60,60);
        late.run();
        expect(pace && stopped && Keyboard.next == null && ime.focus() == 3
                && ime.text.toString().equals("甲乙丙尾"), "长按跨组合每 72ms 一次无加速，出界和迟到任务不再删");
        swipe(true);
        expect(original.contentEquals(ime.text) && ime.focus()==20, "跨组合长按仅将上屏部分合成一次撤回");

        reset();
        ime.text.append("甲尾");
        ime.trailing = 1;
        type("64426", "你", "拟");
        tap("词/你");
        EngineWorker.deliver("好", "号");
        swipe(false);
        expect(ime.text.length()==0 && Keyboard.raw.isEmpty() && Keyboard.staged.isEmpty(), "正文和中途选段一起上滑清空");
        swipe(true);
        expect("甲尾".contentEquals(ime.text) && ime.focus()==1 && "你".equals(Keyboard.staged)
                && "426".equals(Keyboard.raw), "下滑还原中间光标、选段和余码");
        tap("退格");
        expect("64426".equals(Keyboard.raw) && Keyboard.staged.isEmpty(), "撤回后点删可重选前段");
        EngineWorker.deliver("你", "拟");
        tap("词/拟");
        EngineWorker.deliver("好", "号");
        tap("词/好");
        expect("甲拟好尾".contentEquals(ime.text) && ime.focus()==3, "改选整句只落在原光标一次");
    }

    private static void notifications() {
        for (int variant = 0; variant < 5; variant++) {
            reset();
            tap("英文","A","b");
            if (variant==4) notice(0,1);
            tap("退格");
            if (variant==4) { notice(1,2); notice(2,1); }
            if (variant==1) { notice(0,1); notice(1,2); notice(2,1); }
            if (variant==2) { notice(0,2); notice(2,1); }
            if (variant==3) { ime.trailing=1; notice(1,0); ime.trailing=0; notice(0,1); }
            swipe(true);
            expect((variant==3 ? "A" : "Ab").contentEquals(ime.text), "英文快打点删撤回，选区次序 " + variant);
        }
        reset();
        tap("英文","A","b");
        swipe(false);
        notice(0,1);
        notice(1,2);
        notice(2,0);
        swipe(true);
        expect("Ab".contentEquals(ime.text) && ime.focus()==2, "英文快打后清空，迟到的上屏通知不丢整步撤回");

        reset();
        tap("英文","A","b","退格");
        ime.unknownCursor = true;
        notice(0,2);
        ime.unknownCursor = false;
        notice(2,1);
        swipe(true);
        expect("A".contentEquals(ime.text), "不能核对真实光标时丢弃已失配的记录");
        for (int variant = 0; variant < 4; variant++) {
            reset();
            InputSettings.RESTORE_PINYIN.save(settings,true);
            tap("，");
            type("746946","拼音","拼");
            tap("词/拼音");
            if (variant==1) { notice(0,1); notice(1,3); }
            if (variant==2) notice(0,3);
            if (variant==3) { ime.trailing=2; notice(3,1); ime.trailing=0; notice(1,3); }
            tap("退格");
            expect(variant==3 ? "，拼".contentEquals(ime.text) && Keyboard.raw.isEmpty()
                            : "，".contentEquals(ime.text) && "746946".equals(Keyboard.raw),
                    "标点紧接选词后的整词恢复，选区次序 " + variant);
        }
    }

    private static void repeatedRestore() {
        for (boolean learn : new boolean[]{true,false}) {
            for (String event : new String[]{"同词","改选","首笔迟到","已确认","移开","选区","换连接","不可读","正文已改"}) {
                reset();
                InputSettings.RESTORE_PINYIN.save(settings,true);
                InputSettings.LEARNING.save(settings,learn);
                ime.text.append("甲尾");
                ime.trailing=1;
                type("64426","你号","你高");
                tap("词/你号");
                if (!event.equals("首笔迟到")) notice(1,3);
                tap("退格");
                boolean ok = "甲尾".contentEquals(ime.text) && "64426".equals(Keyboard.raw);
                EngineWorker.deliver("你号","你高");
                String word = event.equals("同词") ? "你号" : "你高";
                tap("词/"+word);
                ok &= ("甲"+word+"尾").contentEquals(ime.text) && ime.focus()==3;
                if (event.equals("首笔迟到") || event.equals("已确认")) notice(1,3);
                if (event.equals("移开")) ime.trailing=3;
                if (event.equals("选区")) ime.anchor=1;
                if (event.equals("换连接")) ime.replaceConnection();
                if (event.equals("不可读")) ime.unknownCursor=true;
                if (event.equals("正文已改")) ime.text.setCharAt(2,'甲');
                notice(3,1);
                ime.trailing=1;
                ime.anchor=-1;
                ime.unknownCursor=false;
                if (event.equals("正文已改")) ime.text.setCharAt(2,'高');
                notice(1,3);
                tap("退格");
                waitForCommit();
                boolean restore = Set.of("同词","改选","首笔迟到").contains(event);
                expect(ok && (restore ? "甲尾" : "甲你尾").contentEquals(ime.text)
                        && ime.focus()==(restore ? 1 : 2) && (restore ? "64426" : "").equals(Keyboard.raw)
                        && data.tier("64426","你号")==0, "恢复拼音后直接重选再退格 " + event + " 学习 " + learn);
            }
        }
    }

    private static void lateCorrections(boolean gestures) {
        Set<String> delayed = Set.of("逐次","合并","整串迟到","跨上屏","合并首删","合并首删早到","合并至原点");
        for (String event : new String[]{"逐次","合并","整串迟到","跨上屏","合并首删","合并首删早到","合并至原点",
                "移开再回","选区","换连接",
                "无法回读","正文已改","越过起点","重复退格","已收到新上屏","恢复原码"}) {
            reset();
            ime.text.append("甲尾");
            ime.trailing=1;
            type("64426","你好","你号");
            tap("词/你好");
            if (!Set.of("整串迟到","合并首删","合并首删早到","合并至原点").contains(event)) notice(1,3);
            erase(2);
            if (event.equals("跨上屏")) notice(3,2);
            if (event.equals("合并首删早到")) notice(1,2);
            if (event.equals("恢复原码")) InputSettings.RESTORE_PINYIN.save(settings,true);
            type("64426","你好","你号");
            tap("词/你号");
            boolean correct = "甲你号尾".contentEquals(ime.text) && ime.focus()==3
                    && data.tier("64426","你好")==0;
            switch (event) {
                case "整串迟到": notice(1,3); notice(3,2); notice(2,1); break;
                case "逐次": notice(3,2); notice(2,1); break;
                case "合并首删": notice(1,2); notice(2,1); break;
                case "合并至原点": notice(1,1); break;
                case "合并首删早到":
                case "跨上屏": notice(2,1); break;
                case "移开再回": ime.trailing=2; notice(3,2); ime.trailing=1; notice(2,3); break;
                case "选区": ime.anchor=1; ime.onUpdateSelection(3,3,1,3,-1,-1); ime.anchor=-1; break;
                case "换连接": ime.replaceConnection(); notice(3,1); break;
                case "无法回读": ime.unknownCursor=true; notice(3,1); ime.unknownCursor=false; break;
                case "正文已改": ime.text.setCharAt(2,'好'); notice(3,1); ime.text.setCharAt(2,'号'); break;
                case "越过起点": notice(3,0); break;
                case "重复退格": notice(3,2); notice(3,2); break;
                case "已收到新上屏": notice(1,3); notice(3,1); break;
                default: notice(3,1);
            }
            notice(1,3);
            if (event.equals("恢复原码")) {
                tap("退格");
                waitForCommit();
                correct &= "甲尾".contentEquals(ime.text) && ime.focus()==1 && "64426".equals(Keyboard.raw)
                        && data.tier("64426","你好")==0;
            } else {
                waitForCommit();
                int expected = delayed.contains(event) ? 1 : 0;
                correct &= data.tier("64426","你好")==expected;
            }
            expect(correct, "改选后迟到退格 " + event + " 手势开关 " + gestures);
        }
    }

    private static void corrections() {
        for (String action : new String[]{"原位","光标已移动","连接已换","前次上屏通知迟到","撤回又删"}) {
            reset();
            ime.text.append("甲");
            type("744",SHI);
            tap("词/是");
            erase(1);
            if (action.equals("光标已移动")) ime.trailing=1;
            if (action.equals("连接已换")) ime.replaceConnection();
            if (action.equals("前次上屏通知迟到")) { notice(1,2); notice(2,1); }
            if (action.equals("撤回又删")) { swipe(true); tap("退格"); }
            type("744",SHI);
            tap("词/时");
            waitForCommit();
            int expected = action.equals("原位") || action.equals("前次上屏通知迟到") ? 1 : 0;
            expect(data.tier("744","是")==expected && data.count("是\tshi")==0
                    && data.count("时\tshi")==1, "删光后同码改选降权 " + action);
        }
        for (boolean gestures : new boolean[]{true,false}) {
            InputSettings.DELETE_SWIPE.save(settings,gestures);
            lateCorrections(gestures);
            for (int variant=0; variant<3; variant++) {
                reset();
                ime.text.append("甲");
                type("744",SHI);
                tap("词/是");
                erase(1);
                if (variant==1) tap("7");
                notice(1,2);
                notice(2,1);
                if (variant==2) { ime.trailing=1; notice(1,0); ime.trailing=0; notice(0,1); }
                if (variant!=1) tap("7");
                tap("4","4");
                EngineWorker.deliver(SHI);
                tap("词/时");
                waitForCommit();
                expect(data.tier("744","是")== (variant==2 ? 0 : 1),
                        "上屏通知晚于回删，重敲交错 " + variant + " 手势开关 " + gestures);
            }
            for (int variant=0; variant<4; variant++) {
                reset();
                type("64426","你好","你号");
                tap("词/你好");
                if(Keyboard.suggestions.length>0) tap("退格");
                notice(0,2);
                Keyboard.holdErase();
                Keyboard.tick();
                Keyboard.repeat.stop();
                if (variant==1) { notice(2,1); notice(1,0); }
                if (variant==2) notice(2,0);
                if (variant==3) { notice(2,0); notice(0,1); notice(1,0); }
                type("64426","你好","你号");
                tap("词/你号");
                waitForCommit();
                expect("你号".contentEquals(ime.text) && data.tier("64426","你好")== (variant==3 ? 0 : 1),
                        "两字连删改选，通知次序 " + variant + " 手势开关 " + gestures);
            }
        }
        InputSettings.DELETE_SWIPE.save(settings,true);
    }

    private static void typing() {
        reset();
        for (int i=0;i<8;i++) tap("5");
        for (int i=0;i<5;i++) tap("6","4");
        expect("555555556464646464".equals(Keyboard.raw) && Keyboard.raw.equals(EngineWorker.input)
                && ime.text.length()==0,"同键八次加双键交替五组未等回包");
        for (int i=0;i<18;i++) tap("退格");
        expect(Keyboard.raw.isEmpty() && EngineWorker.pending==null, "快速退完不留组合或查询");
        for (boolean slow : new boolean[]{false,true}) {
            for (boolean hold : new boolean[]{false,true}) {
                reset();
                tap("6","4","分词","4","2","6");
                if (!slow) EngineWorker.deliver("你");
                tap("数字","2","8");
                if (hold) { Keyboard.holdErase(); Keyboard.tick(); Keyboard.repeat.stop(); }
                else tap("退格","退格");
                if (slow) EngineWorker.deliver("你");
                String label="，慢查="+slow+" 长按="+hold;
                expect("你".contentEquals(ime.text) && Keyboard.mode==JiugongService.Mode.NUMBERS,
                        "切数字页接两键再删两次"+label);
                swipe(true);
                expect((hold?"你28":"你2").contentEquals(ime.text), "切页排队退格按手势分组"+label);
                tap("返回");
                expect("426".equals(Keyboard.raw) && Keyboard.mode==JiugongService.Mode.PINYIN,
                        "切回中文保留未消费部分"+label);
            }
        }
        reset();
        tap("6","4","数字","2","8");
        Keyboard.holdErase();
        Keyboard.tick();
        EngineWorker.deliver("你");
        expect(Keyboard.next==null && "你".contentEquals(ime.text), "长按中切页拆旧键，计时器停止且保留已触发的连删");
        swipe(true);
        expect("你28".contentEquals(ime.text), "旧键先结束再分派的两次连删仍整步恢复");
        for (boolean send : new boolean[]{false,true}) {
            reset();
            EditorInfo e = new EditorInfo();
            e.inputType=TYPE_CLASS_TEXT;
            e.imeOptions=send ? EditorInfo.IME_ACTION_SEND : EditorInfo.IME_FLAG_NO_ENTER_ACTION;
            ime.onStartInput(e,false);
            ime.onStartInputView(e,false);
            ime.onWindowShown();
            ime.handlesAction=send;
            int actions=ime.editorActions, enters=ime.enters;
            type("64426","你");
            tap("词/你");
            String reading=Keyboard.display.replace("'","");
            tap("回车");
            expect(("你"+reading).contentEquals(ime.text) && Keyboard.staged.isEmpty() && Keyboard.raw.isEmpty()
                    && ime.editorActions==actions && ime.enters==enters, "余码查词中第一次回车只确认，发送="+send);
            tap("回车");
            expect(ime.editorActions==actions+(send?1:0) && ime.enters==enters+(send?0:1), "再按执行编辑器动作一次，发送="+send);
        }
        ime.handlesAction=false;
    }

    private static String slide(String labels, int index, int y) {
        SelectionStrip strip=SelectionTest.strip(labels,360,180);
        int x=(strip.edge(index)+strip.edge(index+1))/2;
        strip.move(x,y);
        return strip.finish(x,y);
    }

    private static void strips() {
        reset();
        String nine=SelectionStrip.nine('7');
        expect(slide(nine,0,199)==null,"九键滑出纵向容差后松手取消");
        tap(slide(nine,3,40),"4");
        expect("SG".equals(Keyboard.raw) && ime.text.length()==0, "九键滑选 S 继续短按 4");
        tap("回车","英文");
        String english=SelectionStrip.english("q",EnglishGrid.hold(0,0));
        expect(slide(english,2,-60)==null,"英文滑出上方容差后松手取消");
        boolean shift=Keyboard.uppercase;
        tap(slide(english,0,40),slide(english,2,40),slide(english,1,94));
        expect("SGQq1".contentEquals(ime.text) && Keyboard.uppercase==shift, "英文连滑大小写和默认角标保留 Shift");
        tap("空格","6");
        expect("SGQq1 ".contentEquals(ime.text) && "6".equals(Keyboard.raw), "英文滑选后空格返回再打九键");
        reset();
        tap(Punctuation.alternate("「"),Punctuation.alternate("『"));
        expect("（【】）".contentEquals(ime.text) && ime.focus()==2, "长按两种左引号嵌套成对，光标居中");
        SpaceSwipe space = new SpaceSwipe(16, Keyboard.dispatch);
        space.start(80,20,false);
        space.move(61,20);
        boolean clicked=space.finish(48,20);
        expect(!clicked && ime.focus()==0 && ime.text.length()==4,"空格左滑余量跨事件累计，抬手不插空格");
        tap(Punctuation.alternate("」"),Punctuation.alternate("』"));
        expect("）】（【】）".contentEquals(ime.text) && ime.focus()==2,"长按右引号在移动后光标处各插一个");
        tap("6","4");
        space.start(60,20,true);
        expect(!space.finish(100,20) && ime.focus()==2 && "64".equals(Keyboard.raw), "组合中横滑空格不移动也不选词");
    }

    static void run() {
        deletes();
        notifications();
        repeatedRestore();
        corrections();
        typing();
        strips();
        if (failures!=0) throw new AssertionError("gesture failures="+failures);
    }
}
