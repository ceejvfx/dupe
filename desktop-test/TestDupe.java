import com.cjd.ziijhaydupe.*;
import java.util.*;
public class TestDupe {
    static int fail=0;
    static void eq(String a,String b){ if(!a.equals(b)){System.out.println("FAIL: '"+a+"' != '"+b+"'");fail++;} }
    static void key(String name,String want){ eq(NameNormalizer.normalizeBase(name),want); }
    static DupeEngine.FileItem fh(String n,String u,String f,long sz,long mod,String hash){
        DupeEngine.FileItem i=new DupeEngine.FileItem(n,u,f,sz,mod,false); i.quickHash=hash; return i; }
    public static void main(String[] x){
        key("1. Example.mp3","example");
        key("Example.mp3","example");
        key("01 - Example.mp3","example");
        key("1) Example.mp3","example");
        key("01_Example.mp3","example");
        key("[1] Example.mp3","example");
        key("Example (1).mp3","example");
        key("Example - Copy.mp3","example");
        key("Copy of Example.mp3","example");
        key("Example_copy.mp3","example");
        key("01. Example (1) - Copy.mp3","example");
        key("My_Song-Name.mp3","my song name");
        key("7years.mp3","7years");
        key("1989.mp3","1989");
        key("Track 01.mp3","track 01");
        eq(NameNormalizer.cleanedName("27. You Don't Know Me.mp3"),"You Don't Know Me.mp3");
        eq(NameNormalizer.cleanedName("39. raindrops (an angel cried).mp3"),"raindrops (an angel cried).mp3");
        eq(NameNormalizer.cleanedName("42. R.E.M.mp3"),"R.E.M.mp3");
        eq(NameNormalizer.cleanedName("01 - Moonlight.mp3"),"Moonlight.mp3");
        eq(NameNormalizer.cleanedName("[27] Song.mp3"),"Song.mp3");
        if(NameNormalizer.cleanedName("Moonlight.mp3")!=null){System.out.println("FAIL clean null");fail++;}
        if(NameNormalizer.cleanedName("1989.mp3")!=null){System.out.println("FAIL 1989");fail++;}
        eq(NameNormalizer.extensionOf("a.MP3"),".mp3");
        eq(NameNormalizer.extensionOf(".nomedia"),"");
        // grouping + keeper + never-delete-all
        List<DupeEngine.FileItem> items=new ArrayList<>();
        items.add(fh("1. Example.mp3","u1","Music",100,2000,"hA"));
        items.add(fh("Example.mp3","u2","Download",100,1000,"hA"));
        items.add(fh("Example (1).mp3","u3","Download",100,3000,"hA"));
        items.add(new DupeEngine.FileItem("Example.flac","u4","Music",900,1000,false));
        items.add(new DupeEngine.FileItem("Unique.mp3","u5","Music",50,1000,false));
        List<DupeEngine.Group> gs=DupeEngine.group(items,true);
        System.out.println("groups="+gs.size());
        DupeEngine.Group g=gs.get(0);
        eq(g.keeper().name,"Example (1).mp3"); // default: latest copy
        if(g.markedCount()!=2){System.out.println("FAIL marked="+g.markedCount());fail++;}
        if(DupeEngine.toggleMarked(g,g.keeper())){System.out.println("FAIL delete-all allowed");fail++;}
        // diff-type: flac claimed? no—same-type group claimed mp3s, flac alone -> no diff group
        // copy numbers
        if(NameNormalizer.copyNumber("Example(1).mp3")!=1){System.out.println("FAIL cn1");fail++;}
        if(NameNormalizer.copyNumber("Example (2).mp3")!=2){System.out.println("FAIL cn2");fail++;}
        if(NameNormalizer.copyNumber("Example(10).mp3")!=10){System.out.println("FAIL cn10");fail++;}
        if(NameNormalizer.copyNumber("Example.mp3")!=0){System.out.println("FAIL cn0");fail++;}
        if(NameNormalizer.copyNumber("Example - Copy (2).mp3")!=2){System.out.println("FAIL cncopy2");fail++;}
        if(NameNormalizer.copyNumber("Example - Copy.mp3")!=1){System.out.println("FAIL cncopy");fail++;}
        if(NameNormalizer.copyNumber("1. Example.mp3")!=1){System.out.println("FAIL cnlead");fail++;}
        // full clean name
        eq(NameNormalizer.fullCleanName("Example(2).mp3"),"Example.mp3");
        eq(NameNormalizer.fullCleanName("01. Example (1) - Copy.mp3"),"Example.mp3");
        eq(NameNormalizer.fullCleanName("Copy of Example - Copy (3).mp3"),"Example.mp3");
        eq(NameNormalizer.fullCleanName("42. R.E.M (1).mp3"),"R.E.M.mp3");
        eq(NameNormalizer.fullCleanName("39. raindrops (an angel cried).mp3"),"raindrops (an angel cried).mp3");
        if(NameNormalizer.fullCleanName("Example.mp3")!=null){System.out.println("FAIL fcn null");fail++;}
        // keeper rules: (10) beats (2) beats (1) beats plain
        List<DupeEngine.FileItem> it2=new ArrayList<>();
        it2.add(fh("Example.mp3","a1","Download",100,5000,"hA"));
        it2.add(fh("Example(1).mp3","a2","Download",100,4000,"hA"));
        it2.add(fh("Example(2).mp3","a3","Download",100,3000,"hA"));
        it2.add(fh("Example(10).mp3","a4","Download",100,2000,"hA"));
        List<DupeEngine.Group> g2=DupeEngine.group(it2,true,DupeEngine.KeeperRule.LATEST_COPY);
        eq(g2.get(0).keeper().name,"Example(10).mp3");
        if(g2.get(0).markedCount()!=3){System.out.println("FAIL latest marked");fail++;}
        // resuggest to cleanest: keeper plain, marks swap
        DupeEngine.resuggestKeepers(g2,DupeEngine.KeeperRule.CLEANEST_NAME);
        eq(g2.get(0).keeper().name,"Example.mp3");
        if(g2.get(0).keeper().marked){System.out.println("FAIL keeper marked");fail++;}
        if(g2.get(0).markedCount()!=3){System.out.println("FAIL resuggest marked="+g2.get(0).markedCount());fail++;}
        // manual keeper survives resuggest
        int idx=-1; for(int i=0;i<g2.get(0).files.size();i++) if(g2.get(0).files.get(i).name.equals("Example(1).mp3")) idx=i;
        DupeEngine.setKeeper(g2.get(0),idx);
        DupeEngine.resuggestKeepers(g2,DupeEngine.KeeperRule.LATEST_COPY);
        eq(g2.get(0).keeper().name,"Example(1).mp3");
        // newest / largest rules
        List<DupeEngine.FileItem> it3=new ArrayList<>();
        it3.add(new DupeEngine.FileItem("Song.mp3","b1","Music",100,9000,false));
        it3.add(new DupeEngine.FileItem("Song (1).mp3","b2","Music",500,1000,false));
        eq(DupeEngine.group(new ArrayList<>(it3),true,DupeEngine.KeeperRule.NEWEST_FILE).get(0).keeper().name,"Song.mp3");
        List<DupeEngine.Group> g3=DupeEngine.group(new ArrayList<>(it3),true,DupeEngine.KeeperRule.LARGEST_FILE);
        eq(g3.get(0).keeper().name,"Song (1).mp3");
        if(g3.get(0).kind!=DupeEngine.Kind.SAME_NAME||g3.get(0).markedCount()!=0){System.out.println("FAIL it3 review unmarked");fail++;}
        // auto-rename flow: keeper Example(2), others removed -> rename to Example.mp3
        List<DupeEngine.FileItem> it4=new ArrayList<>();
        it4.add(fh("Example.mp3","c1","Download",100,1000,"hA"));
        it4.add(fh("Example(1).mp3","c2","Download",100,2000,"hA"));
        it4.add(fh("Example(2).mp3","c3","Download",100,3000,"hA"));
        List<DupeEngine.Group> g4=DupeEngine.group(it4,true,DupeEngine.KeeperRule.LATEST_COPY);
        eq(g4.get(0).keeper().name,"Example(2).mp3");
        Set<String> removed=new HashSet<>(Arrays.asList("c1","c2"));
        DupeEngine.RenamePlan plan=DupeEngine.planKeeperRenames(g4,removed,it4);
        if(plan.toRename.size()!=1||plan.skippedCollision!=0){System.out.println("FAIL plan size/skip");fail++;}
        else eq(NameNormalizer.fullCleanName(plan.toRename.get(0).name),"Example.mp3");
        // collision: clean name still held by a remaining file -> skip
        Set<String> removed2=new HashSet<>(Arrays.asList("c2"));
        DupeEngine.RenamePlan plan2=DupeEngine.planKeeperRenames(g4,removed2,it4);
        if(!plan2.toRename.isEmpty()||plan2.skippedCollision!=1){System.out.println("FAIL plan collision");fail++;}
        // no removal in group -> no rename
        DupeEngine.RenamePlan plan3=DupeEngine.planKeeperRenames(g4,new HashSet<>(),it4);
        if(!plan3.toRename.isEmpty()||plan3.skippedCollision!=0){System.out.println("FAIL plan none");fail++;}
        // ---- v0.4: privileged path safety + quoting + parsing
        if(!PrivPaths.isSafeSharedPath("/sdcard/Download/Example(2).mp3")){System.out.println("FAIL safe1");fail++;}
        if(!PrivPaths.isSafeSharedPath("/storage/emulated/0/Music/a.mp3")){System.out.println("FAIL safe2");fail++;}
        String[] unsafe={"/system/build.prop","/data/data/com.x/f","/sdcard/../system/x","relative/path.mp3","/sdcard/","/sdcard/a\nb.mp3",null,"/vendor/lib/x.so"};
        for(String u:unsafe){ if(PrivPaths.isSafeSharedPath(u)){System.out.println("FAIL unsafe accepted: "+u);fail++;} }
        eq(PrivPaths.quote("/sdcard/it's.mp3"),"'/sdcard/it'\\''s.mp3'");
        DupeEngine.FileItem pf=PrivPaths.parseStatLine("12345\t1700000000\t/sdcard/Download/27. Song.mp3");
        if(pf==null||!pf.fromPath||pf.size!=12345||pf.modified!=1700000000000L){System.out.println("FAIL parse");fail++;}
        else { eq(pf.name,"27. Song.mp3"); eq(pf.folder,"Download"); }
        if(PrivPaths.parseStatLine("1\t2\t/system/x")!=null){System.out.println("FAIL parse unsafe");fail++;}
        if(PrivPaths.parseStatLine("garbage")!=null){System.out.println("FAIL parse garbage");fail++;}
        // ---- v0.5: literal \t stat output + emulated/0 root
        DupeEngine.FileItem lf=PrivPaths.parseStatLine("999\\t1700000000\\t/storage/emulated/0/Download/Example(2).mp3");
        if(lf==null||lf.size!=999){System.out.println("FAIL parse literal-tab");fail++;}
        else { eq(lf.name,"Example(2).mp3"); eq(lf.folder,"Download"); }
        DupeEngine.FileItem ef=PrivPaths.parseStatLine("5\t1700000000\t/storage/emulated/0/rootfile.mp3");
        if(ef==null){System.out.println("FAIL parse emulated root");fail++;}
        else { eq(ef.folder,"Storage"); }
        // ---- v0.4: file kinds, badges, filter buckets
        eq(FileKind.badge("Song.mp3"),"Music \u00B7 MP3");
        eq(FileKind.badge("IMG_1.JPG"),"Photo \u00B7 JPG");
        eq(FileKind.badge("clip.mkv"),"Video \u00B7 MKV");
        eq(FileKind.badge("report.pdf"),"Document \u00B7 PDF");
        eq(FileKind.badge("game.zip"),"Archive \u00B7 ZIP");
        eq(FileKind.badge("app.apk"),"App \u00B7 APK");
        eq(FileKind.badge("noext"),"Other");
        if(!FileKind.Filter.OTHER.matches(FileKind.Kind.ARCHIVE)){System.out.println("FAIL filter archive");fail++;}
        if(!FileKind.Filter.OTHER.matches(FileKind.Kind.APP)){System.out.println("FAIL filter app");fail++;}
        if(FileKind.Filter.MUSIC.matches(FileKind.Kind.PHOTO)){System.out.println("FAIL filter music");fail++;}
        if(!FileKind.Filter.ALL.matches(FileKind.Kind.OTHER)){System.out.println("FAIL filter all");fail++;}
        // ---- v0.6: leading track number = copy number for keeper
        if(NameNormalizer.copyNumber("33. Let Me Love You.mp3")!=33){System.out.println("FAIL cn33");fail++;}
        if(NameNormalizer.copyNumber("1989.mp3")!=0){System.out.println("FAIL cn1989");fail++;}
        if(NameNormalizer.copyNumber("7years.mp3")!=0){System.out.println("FAIL cn7y");fail++;}
        if(NameNormalizer.copyNumber("2. Song (1).mp3")!=1){System.out.println("FAIL cntrailwins");fail++;}
        List<DupeEngine.FileItem> it5=new ArrayList<>();
        it5.add(fh("1. Dilemma.mp3","d1","Download/Nelly",100,3000,"hA"));
        it5.add(fh("2. Dilemma.mp3","d2","Download/R&B",100,2000,"hA"));
        it5.add(fh("Dilemma.mp3","d3","Download",100,1000,"hA"));
        eq(DupeEngine.group(it5,true,DupeEngine.KeeperRule.LATEST_COPY).get(0).keeper().name,"2. Dilemma.mp3");
        List<DupeEngine.FileItem> it6=new ArrayList<>();
        it6.add(fh("7. Let Me Love You.mp3","e1","Download/R&B",100,3000,"hA"));
        it6.add(fh("33. Let Me Love You.mp3","e2","Download",100,2000,"hA"));
        it6.add(fh("Let Me Love You.mp3","e3","Download",100,1000,"hA"));
        eq(DupeEngine.group(it6,true,DupeEngine.KeeperRule.LATEST_COPY).get(0).keeper().name,"33. Let Me Love You.mp3");
        // ---- v0.6: same physical file via several collections counts once
        List<DupeEngine.FileItem> it7=new ArrayList<>();
        it7.add(new DupeEngine.FileItem("Song.mp3","content://media/external/audio/media/123","Download",100,1000,false,false,"msid:123"));
        it7.add(new DupeEngine.FileItem("Song.mp3","content://media/external/downloads/123","Download",100,1000,false,false,"msid:123"));
        it7.add(new DupeEngine.FileItem("Song.mp3","content://media/external/file/123","Download",100,1000,false));
        it7.add(new DupeEngine.FileItem("Song.mp3","/storage/emulated/0/Download/Song.mp3","Download",100,1000,false,true));
        it7.add(new DupeEngine.FileItem("Song.mp3","content://com.android.externalstorage.documents/tree/primary%3ADownload/document/primary%3ADownload%2FSong.mp3","Download",100,1000,true));
        List<DupeEngine.FileItem> dd=DupeEngine.dedupeItems(it7);
        if(dd.size()!=1){System.out.println("FAIL dedupe size="+dd.size());fail++;}
        if(!DupeEngine.group(it7,true).isEmpty()){System.out.println("FAIL fake self-group");fail++;}
        // distinct copies in different folders are NOT deduped away
        List<DupeEngine.FileItem> it8=new ArrayList<>();
        DupeEngine.FileItem s1=new DupeEngine.FileItem("Song.mp3","content://media/external/audio/media/1","Download",100,1000,false,false,"msid:1"); s1.quickHash="hA"; it8.add(s1);
        DupeEngine.FileItem s2=new DupeEngine.FileItem("Song.mp3","content://media/external/audio/media/2","Music",100,1000,false,false,"msid:2"); s2.quickHash="hA"; it8.add(s2);
        if(DupeEngine.dedupeItems(it8).size()!=2){System.out.println("FAIL dedupe distinct");fail++;}
        // marks reset on regroup: stale marks never leak
        it8.get(0).marked=true; it8.get(1).marked=true;
        List<DupeEngine.Group> g8=DupeEngine.group(it8,true,DupeEngine.KeeperRule.LATEST_COPY);
        if(g8.get(0).markedCount()!=1||g8.get(0).keeper().marked){System.out.println("FAIL mark reset");fail++;}
        // ---- v0.8: only identical content is a duplicate
        // different songs, same name, different size -> hidden by default
        List<DupeEngine.FileItem> v1=new ArrayList<>();
        v1.add(fh("Let Me Love You.mp3","v1","Music",3600000,1000,"hX"));
        v1.add(fh("33. Let Me Love You.mp3","v2","Download",4300000,2000,"hY"));
        if(!DupeEngine.group(new ArrayList<>(v1),false).isEmpty()){System.out.println("FAIL v08 diff-size hidden");fail++;}
        List<DupeEngine.Group> vg=DupeEngine.group(new ArrayList<>(v1),true);
        if(vg.size()!=1||vg.get(0).kind!=DupeEngine.Kind.SAME_NAME||vg.get(0).markedCount()!=0){System.out.println("FAIL v08 diff-size review");fail++;}
        // same name, same size, different hash -> different file
        List<DupeEngine.FileItem> v2=new ArrayList<>();
        v2.add(fh("Song.mp3","w1","Music",100,1000,"hX"));
        v2.add(fh("Song (1).mp3","w2","Download",100,2000,"hY"));
        if(!DupeEngine.group(new ArrayList<>(v2),false).isEmpty()){System.out.println("FAIL v08 diff-hash hidden");fail++;}
        List<DupeEngine.Group> vg2=DupeEngine.group(new ArrayList<>(v2),true);
        if(vg2.size()!=1||vg2.get(0).markedCount()!=0){System.out.println("FAIL v08 diff-hash unmarked");fail++;}
        // Keep this in a review group must not auto-mark anyone
        DupeEngine.setKeeper(vg2.get(0),1);
        if(vg2.get(0).markedCount()!=0){System.out.println("FAIL v08 setKeeper marks");fail++;}
        // v0.9: identical content, different names -> NOT duplicates
        List<DupeEngine.FileItem> v3=new ArrayList<>();
        v3.add(fh("Song.mp3","x1","Music",100,1000,"hA"));
        v3.add(fh("Track01.mp3","x2","Download",100,2000,"hA"));
        if(!DupeEngine.group(new ArrayList<>(v3),false).isEmpty()){System.out.println("FAIL v09 cross-name hidden");fail++;}
        List<DupeEngine.Group> vg3=DupeEngine.group(new ArrayList<>(v3),true);
        if(vg3.size()!=1||vg3.get(0).kind!=DupeEngine.Kind.SAME_CONTENT||vg3.get(0).markedCount()!=0){System.out.println("FAIL v09 cross-name review unmarked");fail++;}
        // v0.9: identical content, different extension -> not exact
        List<DupeEngine.FileItem> v4=new ArrayList<>();
        v4.add(fh("Song.mp3","y1","Music",100,1000,"hA"));
        v4.add(fh("Song.flac","y2","Music",100,2000,"hA"));
        if(!DupeEngine.group(new ArrayList<>(v4),false).isEmpty()){System.out.println("FAIL v09 diff-ext hidden");fail++;}
        List<DupeEngine.Group> vg4=DupeEngine.group(new ArrayList<>(v4),true);
        if(vg4.size()!=1||vg4.get(0).markedCount()!=0){System.out.println("FAIL v09 diff-ext review unmarked");fail++;}
        // v0.9 icon pack: identical bytes, different names, hidden folder
        List<DupeEngine.FileItem> v9=new ArrayList<>();
        v9.add(fh("org.lineageos.aperture.frameworkbaseoverlay.png","i1",".aceself/app_icon_bk",6000,1000,"hI"));
        v9.add(fh("com.tenx.systemui.signalbar_g.png","i2",".aceself/app_icon_bk",6000,1000,"hI"));
        v9.add(fh("com.tenx.systemui.wifibar_a.png","i3",".aceself/app_icon_bk",6000,1000,"hI"));
        if(!DupeEngine.group(new ArrayList<>(v9),false).isEmpty()){System.out.println("FAIL v09 iconpack hidden");fail++;}
        List<DupeEngine.Group> vg9=DupeEngine.group(new ArrayList<>(v9),true);
        if(vg9.size()!=1||vg9.get(0).kind!=DupeEngine.Kind.SAME_CONTENT||vg9.get(0).markedCount()!=0){System.out.println("FAIL v09 iconpack review");fail++;}
        // v0.9: exact pair + different-name identical third -> pair only by default
        List<DupeEngine.FileItem> v10=new ArrayList<>();
        v10.add(fh("Example.mp3","j1","Music",100,1000,"hA"));
        v10.add(fh("Example(2).mp3","j2","Download",100,2000,"hA"));
        v10.add(fh("Other.mp3","j3","Download",100,3000,"hA"));
        List<DupeEngine.Group> vg10=DupeEngine.group(new ArrayList<>(v10),false);
        if(vg10.size()!=1||vg10.get(0).kind!=DupeEngine.Kind.EXACT||vg10.get(0).files.size()!=2||vg10.get(0).markedCount()!=1){System.out.println("FAIL v09 exact pair only");fail++;}
        // v0.9 hidden folder detection
        if(!DupeEngine.isHiddenFolderPath(".aceself/app_icon_bk")){System.out.println("FAIL v09 hidden1");fail++;}
        if(!DupeEngine.isHiddenFolderPath("Download/.hidden/x")){System.out.println("FAIL v09 hidden2");fail++;}
        if(DupeEngine.isHiddenFolderPath("Download/Music")){System.out.println("FAIL v09 hidden3");fail++;}
        if(DupeEngine.isHiddenFolderPath("")){System.out.println("FAIL v09 hidden4");fail++;}
        // different content, different extension: hidden default, DIFF_TYPE unmarked when shown
        List<DupeEngine.FileItem> v5=new ArrayList<>();
        v5.add(fh("Song.mp3","z1","Music",100,1000,"hX"));
        v5.add(fh("Song.flac","z2","Music",900,2000,"hY"));
        if(!DupeEngine.group(new ArrayList<>(v5),false).isEmpty()){System.out.println("FAIL v08 diff-type hidden");fail++;}
        List<DupeEngine.Group> vg5=DupeEngine.group(new ArrayList<>(v5),true);
        if(vg5.size()!=1||vg5.get(0).kind!=DupeEngine.Kind.DIFF_TYPE||vg5.get(0).markedCount()!=0){System.out.println("FAIL v08 diff-type review");fail++;}
        // exact pair + same-name different third: default shows only exact pair
        List<DupeEngine.FileItem> v6=new ArrayList<>();
        v6.add(fh("Song.mp3","p1","Music",100,1000,"hA"));
        v6.add(fh("Song (1).mp3","p2","Download",100,2000,"hA"));
        v6.add(fh("Song (2).mp3","p3","Download",200,3000,"hB"));
        List<DupeEngine.Group> vg6=DupeEngine.group(new ArrayList<>(v6),false);
        if(vg6.size()!=1||vg6.get(0).files.size()!=2||vg6.get(0).markedCount()!=1){System.out.println("FAIL v08 exact pair only");fail++;}
        // unreadable (null hash) same name/size -> never exact, review only
        List<DupeEngine.FileItem> v7=new ArrayList<>();
        v7.add(new DupeEngine.FileItem("Song.mp3","q1","Music",100,1000,false));
        v7.add(new DupeEngine.FileItem("Song (1).mp3","q2","Download",100,2000,false));
        if(!DupeEngine.group(new ArrayList<>(v7),false).isEmpty()){System.out.println("FAIL v08 null-hash hidden");fail++;}
        // hashCandidates: only shared sizes, no zero-byte
        List<DupeEngine.FileItem> v8=new ArrayList<>();
        v8.add(new DupeEngine.FileItem("a.mp3","r1","Music",100,1000,false));
        v8.add(new DupeEngine.FileItem("b.mp3","r2","Music",100,1000,false));
        v8.add(new DupeEngine.FileItem("c.mp3","r3","Music",200,1000,false));
        v8.add(new DupeEngine.FileItem("d.mp3","r4","Music",0,1000,false));
        v8.add(new DupeEngine.FileItem("e.mp3","r5","Music",0,1000,false));
        if(DupeEngine.hashCandidates(v8).size()!=2){System.out.println("FAIL v08 hashCandidates");fail++;}
        // ---- v0.12: restricted hashing candidates
        List<DupeEngine.FileItem> hc=new ArrayList<>();
        hc.add(new DupeEngine.FileItem("Song.mp3","h1","Music",100,1000,false));
        hc.add(new DupeEngine.FileItem("Song (1).mp3","h2","Download",100,1000,false));
        hc.add(new DupeEngine.FileItem("Other.mp3","h3","Music",100,1000,false));
        hc.add(new DupeEngine.FileItem("Big.mp4","h4","Movies",999,1000,false));
        hc.add(new DupeEngine.FileItem("Big (1).mp4","h5","Movies",888,1000,false));
        if(DupeEngine.hashCandidates(hc,false).size()!=2){System.out.println("FAIL v12 hashCandidates restricted");fail++;}
        if(DupeEngine.hashCandidates(hc,true).size()!=3){System.out.println("FAIL v12 hashCandidates all");fail++;}
        // ---- v0.12: collection labels are not folders (no false dedupe)
        List<DupeEngine.FileItem> lab=new ArrayList<>();
        lab.add(new DupeEngine.FileItem("Song.mp3","content://media/external/audio/media/11","Music",100,1000,false,false,"msid:11"));
        lab.add(new DupeEngine.FileItem("Song.mp3","content://media/external/audio/media/12","Music",100,1000,false,false,"msid:12"));
        if(DupeEngine.dedupeItems(lab).size()!=2){System.out.println("FAIL v12 label dedupe");fail++;}
        // explicit path identity bridges MediaStore <-> SAF, SD volume does not collide
        List<DupeEngine.FileItem> bridge=new ArrayList<>();
        bridge.add(new DupeEngine.FileItem("Song.mp3","content://media/external/audio/media/21","Music/Album",100,1000,false,false,"msid:21|path:music/album/song.mp3"));
        bridge.add(new DupeEngine.FileItem("Song.mp3","content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2FAlbum%2FSong.mp3","Album",100,1000,true,false,"path:music/album/song.mp3"));
        bridge.add(new DupeEngine.FileItem("Song.mp3","content://com.android.externalstorage.documents/tree/1234-ABCD%3AMusic/document/1234-ABCD%3AMusic%2FAlbum%2FSong.mp3","Album",100,1000,true,false,"path:1234-abcd:music/album/song.mp3"));
        if(DupeEngine.dedupeItems(bridge).size()!=2){System.out.println("FAIL v12 bridge/volume dedupe="+DupeEngine.dedupeItems(bridge).size());fail++;}
        // null uri items do not dedupe into one
        List<DupeEngine.FileItem> nulls=new ArrayList<>();
        nulls.add(new DupeEngine.FileItem("A.mp3",null,"Music/X",100,1000,false));
        nulls.add(new DupeEngine.FileItem("B.mp3",null,"Music/Y",100,1000,false));
        if(DupeEngine.dedupeItems(nulls).size()!=2){System.out.println("FAIL v12 null uri dedupe");fail++;}
        // NFC name comparison
        eq(NameNormalizer.normalizeBase("Cafe\u0301.mp3"),NameNormalizer.normalizeBase("Caf\u00e9.mp3"));
        // ---- v0.12: catalogue picks newest duplicate entry; deep JSON fails cleanly
        String cat="{\"apps\":[{\"package\":\"com.cjd.ziijhaydupe\",\"versionCode\":9,\"versionName\":\"0.9\"},{\"package\":\"com.cjd.ziijhaydupe\",\"versionCode\":12,\"versionName\":\"0.12\"}]}";
        Catalogue.Entry ce=Catalogue.entryFor(cat,"com.cjd.ziijhaydupe");
        if(ce==null||ce.versionCode!=12){System.out.println("FAIL v12 catalogue newest");fail++;}
        StringBuilder deep=new StringBuilder();
        for(int i=0;i<500;i++) deep.append('[');
        for(int i=0;i<500;i++) deep.append(']');
        if(Catalogue.isCatalogue(deep.toString())){System.out.println("FAIL v12 deep json");fail++;}

        // ---- v0.13 safety regressions: ONLY exact same
        // name+content pre-marks. Same name/different
        // content, same content/different name, and
        // similar photos must NEVER be pre-marked.
        List<DupeEngine.FileItem> safe=new ArrayList<>();
        safe.add(fh("Song.mp3","s1","Music",100,1000,"hX"));
        safe.add(fh("Song.mp3","s2","Download",200,1000,"hY")); // same name, diff content
        safe.add(fh("icon_a.png","s3","Pack",50,1000,"hZ"));
        safe.add(fh("icon_b.png","s4","Pack",50,1000,"hZ")); // same content, diff name
        safe.add(fh("1. Exact.mp3","s5","Music",300,1000,"hE"));
        safe.add(fh("Exact.mp3","s6","Download",300,1000,"hE")); // exact
        for(DupeEngine.Group sg:DupeEngine.group(safe,true)){
            if(sg.kind==DupeEngine.Kind.EXACT){
                if(sg.markedCount()!=1){System.out.println("FAIL v13 exact marked="+sg.markedCount());fail++;}
            } else if(sg.markedCount()!=0){
                System.out.println("FAIL v13 review group pre-marked kind="+sg.kind);fail++;
            }
        }
        // similar photos: near hashes group, far do not, none marked
        int[] grad=new int[72]; int[] grad2=new int[72]; int[] flat=new int[72];
        for(int yy=0;yy<8;yy++)for(int xx=0;xx<9;xx++){grad[yy*9+xx]=255-xx*20;grad2[yy*9+xx]=250-xx*20+(yy==0&&xx==0?-30:0);flat[yy*9+xx]=128;}
        long ph1=PhotoSimilarity.dHash(grad), ph2=PhotoSimilarity.dHash(grad2), ph3=PhotoSimilarity.dHash(flat);
        if(!PhotoSimilarity.similar(ph1,ph2)){System.out.println("FAIL v13 phash similar dist="+PhotoSimilarity.distance(ph1,ph2));fail++;}
        if(PhotoSimilarity.similar(ph1,ph3)){System.out.println("FAIL v13 phash far grouped");fail++;}
        List<DupeEngine.FileItem> pics=new ArrayList<>();
        DupeEngine.FileItem pa=new DupeEngine.FileItem("IMG_1.jpg","p1","DCIM",1000,1000,false);
        DupeEngine.FileItem pb=new DupeEngine.FileItem("IMG_2.jpg","p2","DCIM",900,2000,false);
        DupeEngine.FileItem pc=new DupeEngine.FileItem("IMG_3.jpg","p3","DCIM",800,3000,false);
        pa.perceptualHash=ph1;pa.hasPerceptualHash=true;
        pb.perceptualHash=ph2;pb.hasPerceptualHash=true;
        pc.perceptualHash=ph3;pc.hasPerceptualHash=true;
        pa.marked=true; // even a stale mark must be cleared
        pics.add(pa);pics.add(pb);pics.add(pc);
        List<DupeEngine.Group> sim=PhotoSimilarity.groupSimilar(pics,null);
        if(sim.size()!=1||sim.get(0).files.size()!=2){System.out.println("FAIL v13 similar groups="+sim.size());fail++;}
        if(sim.size()==1&&(sim.get(0).kind!=DupeEngine.Kind.SIMILAR_PHOTO||sim.get(0).markedCount()!=0)){
            System.out.println("FAIL v13 similar pre-marked");fail++;}
        // excluded (exact-group) photos never reappear as similar
        java.util.Set<String> excl=new java.util.HashSet<>(Arrays.asList("p1"));
        if(!PhotoSimilarity.groupSimilar(pics,excl).isEmpty()){System.out.println("FAIL v13 similar exclude");fail++;}
        // resuggest/setKeeper on similar group never auto-marks
        if(sim.size()==1){
            DupeEngine.resuggestKeepers(sim,DupeEngine.KeeperRule.NEWEST_FILE);
            DupeEngine.setKeeper(sim.get(0),1);
            if(sim.get(0).markedCount()!=0){System.out.println("FAIL v13 similar keeper auto-mark");fail++;}
        }
        // what's-new: only after an update, never fresh/same
        if(WhatsNew.shouldShow(0,13)||WhatsNew.shouldShow(13,13)||!WhatsNew.shouldShow(12,13)){
            System.out.println("FAIL v13 whatsnew");fail++;}
        if(!WhatsNew.OFFLINE_LINE.contains("Works offline")||!WhatsNew.BODY.contains("scrolled and closed properly")||!WhatsNew.BODY.contains("same name AND same contents")){System.out.println("FAIL v16 whatsnew");fail++;}
        // schedule policy
        if(SchedulePolicy.periodMillis(SchedulePolicy.OFF)!=0
            ||SchedulePolicy.periodMillis(SchedulePolicy.DAILY)!=24L*3600*1000
            ||SchedulePolicy.normalize(99)!=SchedulePolicy.OFF){
            System.out.println("FAIL v13 schedule");fail++;}
        // accent themes normalize
        if(AccentThemes.normalize(-1)!=0||AccentThemes.normalize(99)!=0
            ||AccentThemes.NAMES.length!=AccentThemes.SWATCH.length){
            System.out.println("FAIL v13 accents");fail++;}
        // ---- v0.14: friendly guide / help / empty states
        eq(Friendly.formatBytes(0),"0 B");
        eq(Friendly.formatBytes(1536),"1.5 KB");
        eq(Friendly.formatBytes(1048576),"1 MB");
        eq(Friendly.formatBytes(-5),"0 B");
        eq(Friendly.formatDuration(7380000),"2h 3m");
        eq(Friendly.shortName("/sdcard/Music/Example.mp3"),"Example.mp3");
        if(GuideLogic.emptyState(false,0)!=GuideLogic.NO_SCAN_YET
            ||GuideLogic.emptyState(false,3)!=GuideLogic.NO_SCAN_YET
            ||GuideLogic.emptyState(true,0)!=GuideLogic.NOTHING_FOUND
            ||GuideLogic.emptyState(true,2)!=GuideLogic.HAS_RESULTS){
            System.out.println("FAIL v14 emptyState");fail++;}
        if(!GuideLogic.shouldShowGuide(false,false)
            ||GuideLogic.shouldShowGuide(true,false)
            ||GuideLogic.shouldShowGuide(false,true)){
            System.out.println("FAIL v14 shouldShowGuide");fail++;}
        // what's-new waits for the guide, never stacks dialogs
        if(GuideLogic.shouldShowWhatsNew(14,15,false)
            ||!GuideLogic.shouldShowWhatsNew(14,15,true)
            ||GuideLogic.shouldShowWhatsNew(0,15,true)){
            System.out.println("FAIL v14 whatsnew/guide");fail++;}
        // guide + help must state the exact rule and the
        // review-only similar-photo rule in plain words
        for(String t:new String[]{GuideLogic.FIRST_RUN_TEXT,GuideLogic.HELP_TEXT}){
            if(!t.contains("same name AND the same")
                ||!t.contains("review-only")
                ||!t.contains("never")
                ||!t.contains("offline")){
                System.out.println("FAIL v14 guide text");fail++;}
        }
        if(!GuideLogic.HELP_TEXT.contains("Normal")
            ||!GuideLogic.HELP_TEXT.contains("Shizuku")
            ||!GuideLogic.HELP_TEXT.contains("Root")
            ||!GuideLogic.HELP_TEXT.contains("permanent")
            ||!GuideLogic.HELP_TEXT.contains("Scheduled scan")){
            System.out.println("FAIL v14 help topics");fail++;}
        // BackNav (v0.16): double-back-to-exit window
        if(BackNav.isExitPress(10000,0)
            ||!BackNav.isExitPress(10000,9000)
            ||!BackNav.isExitPress(10000,8000)
            ||BackNav.isExitPress(10001,8000)
            ||BackNav.isExitPress(9000,10000)
            ||!BackNav.EXIT_HINT.equals("Press Back again to exit")){
            System.out.println("FAIL backnav window");fail++;}
        if(!WhatsNew.BODY.contains("scrolled and closed properly")
            ||!WhatsNew.BODY.contains("same name AND same contents")){
            System.out.println("FAIL whatsnew back/safety");fail++;}
        // Report a problem (v0.18)
        if(!ReportLogic.SUPPORT_EMAIL.equals("carljustinedagohoy@gmail.com")
            ||ReportLogic.readyToSend("  ")
            ||!ReportLogic.readyToSend("It froze")
            ||!ReportLogic.subject("Dupe by CJVFX","0.18",0,"","It froze\nmore")
                .equals("[Dupe by CJVFX v0.18] Bug report: It froze")){
            System.out.println("FAIL report subject/email");fail++;}
        String rb=ReportLogic.body("Dupe by CJVFX",1,"Dark","Please","","",false,"App: x");
        if(!rb.contains("Suggestion for Dupe by CJVFX")
            ||rb.contains("Steps to reproduce")||rb.contains("Screenshot:")
            ||!rb.contains("App: x")){
            System.out.println("FAIL report body optionals");fail++;}
        if(!WhatsNew.BODY.contains("Report a problem")){
            System.out.println("FAIL whatsnew report");fail++;}
        System.out.println(fail==0?"ALL PASS":"FAILURES="+fail);
    }
}
