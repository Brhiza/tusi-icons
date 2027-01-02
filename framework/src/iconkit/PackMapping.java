package iconkit;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/** Merge a signed, bundled appfilter with this device's launcher entries. */
public final class PackMapping {
    private static final Pattern VALID_CLASS=Pattern.compile("[a-zA-Z0-9_$]+(\\.[a-zA-Z0-9_$]+)*");
    private static final String[] SHARED_SDK_ACTIVITY_PREFIXES={
            "io.dcloud.pandoraentry",
            "io.dcloud.pandoraentryactivity",
            "io.dcloud.uniappxv.",
            "io.dcloud.uniapp.",
            "io.dcloud.feature.",
            "io.dcloud.common.",
            "com.unity3d.player.",
            "org.cocos2dx.",
            "com.netease.ntunisdk.",
            "org.chromium.webapk.shell_apk.",
            "com.godot.game.",
            "cn.ommiao.iconpacktemplate.",
            "com.template.iconpack.",
            "com.yitong.mobile.biz.launcher.",
            "com.yitong.mbank.app.",
            "com.sinyee.babybus.splashact",
            "com.sinyee.babybus.android.",
            "com.salmon.film.",
            "com.dragon.read.pages.splash.",
            "com.ss.android.ugc.aweme.splash.",
            "com.alipay.mobile.quinox.",
            "com.mc10086.cmcc.base.",
            "com.alice.toast.mainactivity",
            "com.alice.toast.ui.",
            "android.app.appdetailsactivity",
            "com.tencent.gcloud.msdk.",
            "com.tencent.a.setupinfoactivity",
            "com.follow.clash.mainactivity",
            "com.follow.clash.aliasdefault",
            "com.e4a.runtime.",
            "io.legado.app.ui.",
            "com.tencent.wework.launch.",
            "com.google.firebase.messagingunityplayeractivity",
            "com.epicgames.ue4.",
            "com.androlua.",
            "com.ryanheise.audioservice.",
            "com.qihoo.util.",
            "com.lt.app.",
            "com.baidu.searchbox.splashactivity",
            "com.alibaba.android.rimet.biz.",
            "net.fusionapp.",
            "com.uzmap.pkg.",
            "com.milu.sdk.",
            "com.chaozh.ireader.ui."
    };
    private final List<String> scales=new ArrayList<>();
    private String iconBack, iconMask, iconUpon, scaleOverride;
    private final Map<String,String> items=new LinkedHashMap<>(), packages=new LinkedHashMap<>(),
            calendars=new LinkedHashMap<>();
    private final Map<String,String> unique=new HashMap<>();
    private final Map<String,String> manual=new HashMap<>();
    private final Map<String,String> manualItems=new LinkedHashMap<>();
    private final Set<String> installedComponents=new LinkedHashSet<>();
    private final Set<String> autoMatched=new HashSet<>();
    private Map<String,String> activityClassPkgOwners;
    private Set<String> knownPackagesLower;
    private BinaryXmlWriter.Element cachedRoot;

    private static boolean invalidComponentChars(String component) {
        for(int i=0;i<component.length();i++) {
            char c=component.charAt(i);
            if(Character.isWhitespace(c) || Character.isISOControl(c)
                    || c=='{' || c=='}' || c=='<' || c=='>') return true;
        }
        return false;
    }

    private static String normalize(String component) throws IOException {
        if(component==null) throw new IOException("自选应用入口无效，请重新选择");
        if(component.startsWith("ComponentInfo{") && component.endsWith("}"))
            component=component.substring(14,component.length()-1);
        int separator=component.indexOf('/');
        if(separator<=0 || separator==component.length()-1 || separator!=component.lastIndexOf('/')
                || component.length()>2048 || invalidComponentChars(component))
            throw new IOException("自选应用入口无效，请重新选择");
        String pkg=component.substring(0,separator), cls=component.substring(separator+1);
        return "ComponentInfo{"+pkg+"/"+(cls.startsWith(".")?pkg:"")+cls+"}";
    }

    private static String normalizeOrNull(String component) {
        try { return normalize(component); }
        catch(IOException ignored) { return null; }
    }

    private static String pkg(String component) {
        return component.substring(14,component.indexOf('/'));
    }

    /** Localized device labels are used only during on-device matching. */
    public static final class Labels {
        public Set<String> visible; // null when all entries are visible
        public final Map<String,String> entries=new LinkedHashMap<>(), apps=new HashMap<>(),
                catalog=new HashMap<>();
        private final Map<String,String[]> alternates=new HashMap<>();

        public void readAlternates(InputStream input) throws IOException {
            java.io.BufferedReader rows=new java.io.BufferedReader(
                    new java.io.InputStreamReader(input,StandardCharsets.UTF_8));
            String line;
            while((line=rows.readLine())!=null) {
                addAlternateRow(line.split("\t",-1));
            }
        }

        public void addAlternateRow(String[] fields) throws IOException {
            if(fields==null || fields.length!=2 || !catalog.containsKey(fields[0]))
                throw new IOException("系统入口名称表无效，请重新安装图标包");
            List<String> valid=new ArrayList<>();
            for(String alias:fields[1].split("[|]")) {
                String normalized=normalizeLabel(alias);
                if(!normalized.isEmpty()) valid.add(normalized);
            }
            if(!valid.isEmpty()) alternates.put(fields[0],valid.toArray(new String[0]));
        }

        private static String normalizeLabel(String value) {
            return value==null?"":value.trim().toLowerCase(Locale.ROOT);
        }

        public void readRow(String[] row) {
            if(row.length==5) catalog.put(row[0],row[1]);
            else if(row.length==3 && catalog.containsKey(row[1])) catalog.put(row[0],catalog.get(row[1]));
        }
    }

    /** Immutable pre-parsed appfilter.xml rules reusable across multiple preferred-icon views. */
    public static final class RawAppFilter {
        final List<String> scales;
        final String iconBack, iconMask, iconUpon;
        final Map<String,String> items;
        final Map<String,String> packages;
        final Map<String,String> calendars;
        final Map<String,String> calendarPackages;

        RawAppFilter(List<String> scales, Map<String,String> items, Map<String,String> packages,
                     Map<String,String> calendars, Map<String,String> calendarPackages) {
            this(scales,null,null,null,items,packages,calendars,calendarPackages);
        }

        RawAppFilter(List<String> scales, String iconBack, String iconMask, String iconUpon,
                     Map<String,String> items, Map<String,String> packages,
                     Map<String,String> calendars, Map<String,String> calendarPackages) {
            this.scales=Collections.unmodifiableList(scales);
            this.iconBack=iconBack;
            this.iconMask=iconMask;
            this.iconUpon=iconUpon;
            this.items=Collections.unmodifiableMap(items);
            this.packages=Collections.unmodifiableMap(packages);
            this.calendars=Collections.unmodifiableMap(calendars);
            this.calendarPackages=Collections.unmodifiableMap(calendarPackages);
        }

        public Map<String,String> itemsMap() { return items; }
        public Map<String,String> packagesMap() { return packages; }
        public Map<String,String> calendarsMap() { return calendars; }
    }

    /** Stream-parse appfilter.xml once without DOM allocation or external entity resolution. */
    public static RawAppFilter parse(InputStream in) throws Exception {
        List<String> scales=new ArrayList<>();
        String[] maskHolder=new String[3]; // back, mask, upon
        Map<String,String> items=new LinkedHashMap<>();
        Map<String,String> packages=new LinkedHashMap<>();
        Map<String,String> calendars=new LinkedHashMap<>();
        Map<String,String> calendarPackages=new HashMap<>();

        SAXParserFactory factory=SAXParserFactory.newInstance();
        factory.setNamespaceAware(false);
        factory.setValidating(false);
        factory.newSAXParser().parse(in,new DefaultHandler() {
            private int depth;
            @Override public InputSource resolveEntity(String publicId,String systemId) {
                return new InputSource(new StringReader(""));
            }
            @Override public void startElement(String uri,String localName,String qName,Attributes attrs)
                    throws SAXException {
                depth++;
                if(depth==1) {
                    if(!"resources".equals(qName))
                        throw new SAXException(new IOException("图标包中的映射格式无法识别"));
                    return;
                }
                if(depth!=2) return;
                try {
                    String rawComponent=attrs.getValue("component");
                    String key=attrs.getValue("drawable");
                    if(key==null) key="";
                    switch(qName) {
                        case "scale": {
                            String factor=attrs.getValue("factor");
                            if(factor!=null) scales.add(factor);
                            return;
                        }
                        case "iconback": {
                            String img=attrs.getValue("img1");
                            if(img!=null && !img.isEmpty()) maskHolder[0]=img;
                            return;
                        }
                        case "iconmask": {
                            String img=attrs.getValue("img1");
                            if(img!=null && !img.isEmpty()) maskHolder[1]=img;
                            return;
                        }
                        case "iconupon": {
                            String img=attrs.getValue("img1");
                            if(img!=null && !img.isEmpty()) maskHolder[2]=img;
                            return;
                        }
                        case "calendar": {
                            String component=normalize(rawComponent);
                            String prefix=attrs.getValue("prefix");
                            if(prefix==null) prefix="";
                            calendars.put(component,prefix);
                            String p=pkg(component);
                            if(!prefix.isEmpty()) calendarPackages.merge(p,prefix,PackMapping::agree);
                            return;
                        }
                        case "item": {
                            String component=normalize(rawComponent);
                            items.put(component,key);
                            return;
                        }
                        case "package": {
                            String name=attrs.getValue("name");
                            if(name==null || name.isEmpty())
                                throw new IOException("图标包中的映射格式无法识别");
                            packages.put(name,key);
                            return;
                        }
                        default:
                            throw new IOException("图标包中的映射格式无法识别");
                    }
                } catch(IOException ex) {
                    throw new SAXException(ex);
                }
            }
            @Override public void endElement(String uri,String localName,String qName) {
                depth--;
            }
        });
        return new RawAppFilter(scales,maskHolder[0],maskHolder[1],maskHolder[2],items,packages,calendars,calendarPackages);
    }

    public PackMapping(InputStream in, Map<String,String> preferred, Map<String,String> choices,
                Set<String> installed) throws Exception {
        this(parse(in),preferred,choices,installed,new Labels());
    }

    public PackMapping(InputStream in, Map<String,String> preferred, Map<String,String> choices,
                Set<String> installed, Labels labels) throws Exception {
        this(parse(in),preferred,choices,installed,labels);
    }

    public PackMapping(RawAppFilter raw, Map<String,String> preferred, Map<String,String> choices,
                Set<String> installed, Labels labels) throws Exception {
        this.scales.addAll(raw.scales);
        this.iconBack=raw.iconBack;
        this.iconMask=raw.iconMask;
        this.iconUpon=raw.iconUpon;
        this.calendars.putAll(raw.calendars);
        Map<String,String> itemKeys=new LinkedHashMap<>(raw.items.size()*2+1);
        Map<String,String> packageKeys=new LinkedHashMap<>(raw.packages.size()*2+1);
        Map<String,String> calendarPackages=raw.calendarPackages;
        Set<String> overriddenItems=new HashSet<>(), overriddenPackages=new HashSet<>();
        Set<String> overriddenPkgIcon=new HashSet<>();

        for(Map.Entry<String,String> e:raw.items.entrySet()) {
            String component=e.getKey(), key=e.getValue();
            String p=pkg(component);
            String icon=preferred.getOrDefault(p+"/"+key,preferred.getOrDefault(key,key));
            items.put(component,icon);
            itemKeys.put(component,key);
            if(!icon.equals(key)) {
                overriddenItems.add(component);
                overriddenPkgIcon.add(p+"\0"+icon);
            }
        }
        for(Map.Entry<String,String> e:raw.packages.entrySet()) {
            String name=e.getKey(), key=e.getValue();
            String icon=preferred.getOrDefault(name+"/"+key,preferred.getOrDefault(key,key));
            packages.put(name,icon);
            packageKeys.put(name,key);
            if(!icon.equals(key)) {
                overriddenPackages.add(name);
                overriddenPkgIcon.add(name+"\0"+icon);
            }
        }

        // Pre-normalize installed components once and collect their package names.
        Map<String,String> normalizedInstalled=new LinkedHashMap<>(installed.size()*2+1);
        Set<String> installedPackages=new HashSet<>();
        Map<String,Integer> counts=new HashMap<>();
        for(String flat:installed) {
            String component=normalizeOrNull(flat);
            if(component==null) continue;
            String p=pkg(component);
            normalizedInstalled.put(flat,component);
            installedComponents.add(component);
            installedPackages.add(p);
            if(labels.visible==null || labels.visible.contains(flat))
                counts.merge(p,1,Integer::sum);
        }

        // Compute unique icons and localized name candidates after deduplication.
        Map<String,Map<String,String>> named=new HashMap<>();
        for(Map.Entry<String,String> entry:items.entrySet()) {
            String component=entry.getKey(), icon=entry.getValue(), p=pkg(component);
            unique.merge(p,icon,PackMapping::agree);
            addNamed(named,labels,installedPackages,p,itemKeys.get(component),icon);
        }
        for(Map.Entry<String,String> entry:packages.entrySet()) {
            String p=entry.getKey(), icon=entry.getValue();
            unique.merge(p,icon,PackMapping::agree);
            addNamed(named,labels,installedPackages,p,packageKeys.get(p),icon);
        }

        // Archive entries exist only when originals are enabled. They must never
        // create a package-wide alias or displace an existing style's exact match.
        List<String> archiveComponents=new ArrayList<>();
        for(String key:preferred.keySet()) {
            if(key.startsWith("ComponentInfo{")) archiveComponents.add(key);
        }
        Collections.sort(archiveComponents);
        for(String rawComponent:archiveComponents) {
            String component=normalize(rawComponent);
            String value=preferred.get(rawComponent);
            if(items.putIfAbsent(component,value)==null) {
                overriddenItems.add(component);
                overriddenPkgIcon.add(pkg(component)+"\0"+value);
            }
        }

        // Use an application label only when it cannot mask another launcher.
        Map<String,String> singleThemes=new HashMap<>();
        for(Map.Entry<String,String> entry:normalizedInstalled.entrySet()) {
            String flat=entry.getKey(), component=entry.getValue(), p=pkg(component);
            String icon=unique.get(p);
            boolean single=(labels.visible==null || labels.visible.contains(flat))
                    && counts.getOrDefault(p,0)==1;
            boolean fromPackageFallback=false;
            if(icon==null && single) {
                icon=items.get(component);
                if(icon==null) {
                    icon=preferred.get(p+"/");
                    fromPackageFallback=icon!=null;
                }
                if(icon!=null) singleThemes.put(p,icon);
            }
            if("".equals(icon) && single && items.containsKey(component)) {
                // A single exact entry is more reliable than its localized label.
                singleThemes.put(p,items.get(component));
            } else if("".equals(icon) && named.containsKey(p)) {
                Map<String,String> candidates=named.get(p);
                String entryLabel=Labels.normalizeLabel(labels.entries.getOrDefault(flat,""));
                icon=entryLabel.isEmpty()?null:candidates.get(entryLabel);
                if(icon==null && single) {
                    String appLabel=Labels.normalizeLabel(labels.apps.get(p));
                    if(!appLabel.isEmpty()) icon=candidates.get(appLabel);
                }
                // Themes have one slot per package. Keep conflicts for multiple launchers.
                if(single && icon!=null && !icon.isEmpty())
                    singleThemes.put(p,items.getOrDefault(component,icon));
            }
            if(icon!=null && !icon.isEmpty() && !items.containsKey(component)) {
                items.put(component,icon);
                autoMatched.add(flat);
                if(fromPackageFallback || overriddenPkgIcon.contains(p+"\0"+icon))
                    overriddenItems.add(component);
                String prefix=calendarPackages.get(p);
                if(prefix!=null && !prefix.isEmpty()) calendars.put(component,prefix);
            }
        }
        // Dynamic date pages belong to the base style and override static icons on launchers.
        calendars.keySet().removeIf(component->
                overriddenItems.contains(component) || overriddenPackages.contains(pkg(component)));
        unique.putAll(singleThemes);
        for(Map.Entry<String,String> custom:choices.entrySet()) {
            String component=normalize(custom.getKey());
            manual.merge(pkg(component),custom.getValue(),PackMapping::agree);
            manualItems.put(component,custom.getValue());
            items.put(component,custom.getValue());
            calendars.remove(component);
        }
    }

    private static void addNamed(Map<String,Map<String,String>> named,Labels labels,
            Set<String> installedPackages,String p,String key,String icon) {
        String name=labels.catalog.get(key);
        if(name==null || !(labels.apps.containsKey(p) || installedPackages.contains(p))) return;
        String normalized=Labels.normalizeLabel(name);
        if(normalized.isEmpty()) return;
        // Never use a label to introduce another package's icon.
        Map<String,String> candidates=named.computeIfAbsent(p,k->new HashMap<>());
        candidates.merge(normalized,icon,PackMapping::agree);
        String[] alternates=labels.alternates.get(key);
        if(alternates!=null) for(String alias:alternates)
            candidates.merge(alias,icon,PackMapping::agree);
    }

    private static String agree(String a,String b) { return a.equals(b)?a:""; }

    /** A theme can hold one icon per package. A single explicit choice overrides defaults. */
    public Map<String,String> themeIcons(Set<String> visible, Set<String> conflicts) throws IOException {
        return themeEntries(visible,false,conflicts);
    }

    /**
     * Resolve theme icon entries. When allowActivityNames is true (HWT/HNT/ITZ),
     * multi-icon packages are rescued using full Activity class names instead of
     * being dropped completely, with a non-dialer package-level fallback when present.
     */
    public Map<String,String> themeEntries(Set<String> visible, boolean allowActivityNames,
                                           Set<String> conflicts) throws IOException {
        return themeEntries(visible,null,allowActivityNames,conflicts);
    }

    /**
     * Resolve theme icon entries. When allowActivityNames is true (HWT/HNT/ITZ/MTZ/Magisk),
     * activity class names are emitted only when necessary: multi-icon packages and manual
     * multi-entry conflicts; single-icon packages emit only their package name.
     */
    public Map<String,String> themeEntries(Set<String> visible, Set<String> installedPackages,
                                           boolean allowActivityNames,
                                           Set<String> conflicts) throws IOException {
        Set<String> normalizedVisible=null;
        Set<String> visiblePkgs=null;
        Set<String> allowed=null;
        if(visible!=null) {
            visiblePkgs=new HashSet<>();
            allowed=new HashSet<>();
            normalizedVisible=new HashSet<>();
            for(String entry:visible) {
                String comp=normalize(entry);
                String p=pkg(comp);
                visiblePkgs.add(p);
                allowed.add(p);
                normalizedVisible.add(comp);
            }
            if(installedPackages!=null) {
                for(String p:installedPackages) {
                    if(p!=null && !p.isEmpty()) allowed.add(p);
                }
            }
        }
        // Detect packages where manual choices do not uniformly cover all known entries.
        Set<String> partialManualPkgs=new HashSet<>();
        if(allowActivityNames && !manual.isEmpty()) {
            Map<String,Set<String>> pkgAllEntries=new HashMap<>();
            for(String comp:items.keySet()) {
                if(!comp.startsWith("ComponentInfo{") || !comp.endsWith("}")) continue;
                String p=pkg(comp);
                if(!manual.containsKey(p)) continue;
                if(normalizedVisible!=null && !normalizedVisible.contains(comp)
                        && !(installedPackages!=null && !visiblePkgs.contains(p) && installedPackages.contains(p))) continue;
                pkgAllEntries.computeIfAbsent(p,k->new HashSet<>()).add(comp);
            }
            for(String comp:installedComponents) {
                if(!comp.startsWith("ComponentInfo{") || !comp.endsWith("}")) continue;
                String p=pkg(comp);
                if(!manual.containsKey(p)) continue;
                if(normalizedVisible!=null && !normalizedVisible.contains(comp)
                        && !(installedPackages!=null && !visiblePkgs.contains(p) && installedPackages.contains(p))) continue;
                pkgAllEntries.computeIfAbsent(p,k->new HashSet<>()).add(comp);
            }
            if(normalizedVisible!=null) {
                for(String comp:normalizedVisible) {
                    if(!comp.startsWith("ComponentInfo{") || !comp.endsWith("}")) continue;
                    String p=pkg(comp);
                    if(!manual.containsKey(p)) continue;
                    pkgAllEntries.computeIfAbsent(p,k->new HashSet<>()).add(comp);
                }
            }
            for(Map.Entry<String,String> e:manual.entrySet()) {
                String p=e.getKey(), mIcon=e.getValue();
                // Keep existing behavior for originally multi-icon packages (unique == "").
                if(mIcon.isEmpty() || "".equals(unique.get(p))) continue;
                Set<String> entries=pkgAllEntries.get(p);
                if(entries==null) continue;
                for(String comp:entries) {
                    String cIcon=items.get(comp);
                    if(cIcon==null || cIcon.isEmpty() || !mIcon.equals(cIcon)) {
                        partialManualPkgs.add(p);
                        break;
                    }
                }
            }
        }
        Map<String,String> pkgMap=new java.util.TreeMap<>(unique);
        for(Map.Entry<String,String> e:manual.entrySet()) {
            String p=e.getKey();
            // For activity-aware theme formats, keep the package-level fallback intact when
            // siblings differ or remain unadapted; manual entries are emitted by class name below.
            if(allowActivityNames && ("".equals(unique.get(p)) || partialManualPkgs.contains(p))) continue;
            pkgMap.put(p,e.getValue());
        }
        if(allowed!=null) {
            pkgMap.keySet().retainAll(allowed);
        }
        Set<String> multiPkgs=new java.util.TreeSet<>();
        pkgMap.entrySet().removeIf(e->{
            if(!e.getValue().isEmpty()) return false;
            multiPkgs.add(e.getKey());
            return true;
        });
        if(allowActivityNames) {
            for(String p:partialManualPkgs) {
                if(allowed==null || allowed.contains(p)) {
                    multiPkgs.add(p);
                }
            }
        }
        if(!allowActivityNames) {
            conflicts.addAll(multiPkgs);
            return pkgMap;
        }
        Map<String,String> result=new java.util.TreeMap<>(pkgMap);
        Set<String> existingLower=new HashSet<>();
        for(String key:result.keySet()) existingLower.add(key.toLowerCase(Locale.ROOT));
        Map<String,String> knownPkgIconsLower=new HashMap<>();
        for(Map.Entry<String,String> e:unique.entrySet()) {
            knownPkgIconsLower.put(e.getKey().toLowerCase(Locale.ROOT),e.getValue());
        }
        for(Map.Entry<String,String> e:manual.entrySet()) {
            String p=e.getKey(), pLow=p.toLowerCase(Locale.ROOT);
            if("".equals(unique.get(p)) || partialManualPkgs.contains(p)) {
                knownPkgIconsLower.put(pLow,"");
            } else {
                knownPkgIconsLower.put(pLow,e.getValue());
            }
        }
        for(String comp:items.keySet()) {
            if(comp.startsWith("ComponentInfo{") && comp.endsWith("}")) {
                knownPkgIconsLower.putIfAbsent(pkg(comp).toLowerCase(Locale.ROOT),"");
            }
        }
        for(String p:packages.keySet()) {
            knownPkgIconsLower.putIfAbsent(p.toLowerCase(Locale.ROOT),"");
        }
        for(String comp:installedComponents) {
            if(comp.startsWith("ComponentInfo{") && comp.endsWith("}")) {
                knownPkgIconsLower.putIfAbsent(pkg(comp).toLowerCase(Locale.ROOT),"");
            }
        }
        if(normalizedVisible!=null) {
            for(String comp:normalizedVisible) {
                if(comp.startsWith("ComponentInfo{") && comp.endsWith("}")) {
                    knownPkgIconsLower.putIfAbsent(pkg(comp).toLowerCase(Locale.ROOT),"");
                }
            }
        }
        if(installedPackages!=null) {
            for(String p:installedPackages) {
                if(p!=null && !p.isEmpty()) knownPkgIconsLower.putIfAbsent(p.toLowerCase(Locale.ROOT),"");
            }
        }
        Map<String,String> globalClsOwners=new HashMap<>();
        for(Map.Entry<String,String> entry:items.entrySet()) {
            String comp=entry.getKey(), icon=entry.getValue();
            if(icon==null || icon.isEmpty()) continue;
            if(!comp.startsWith("ComponentInfo{") || !comp.endsWith("}")) continue;
            String p=pkg(comp);
            int slash=comp.indexOf('/');
            String fullCls=comp.substring(slash+1,comp.length()-1);
            if(!VALID_CLASS.matcher(fullCls).matches() || fullCls.equals(p)) continue;
            String lowCls=fullCls.toLowerCase(Locale.ROOT);
            globalClsOwners.merge(lowCls,icon,PackMapping::agree);
        }
        recordUnadaptedClassOwners(installedComponents,globalClsOwners);
        if(normalizedVisible!=null) {
            recordUnadaptedClassOwners(normalizedVisible,globalClsOwners);
        }
        Map<String,Set<String>> clsDeclarersLower=new HashMap<>();
        for(Map.Entry<String,String> entry:items.entrySet()) {
            String comp=entry.getKey(), icon=entry.getValue();
            if(icon==null || icon.isEmpty()) continue;
            if(!comp.startsWith("ComponentInfo{") || !comp.endsWith("}")) continue;
            String p=pkg(comp);
            int slash=comp.indexOf('/');
            String fullCls=comp.substring(slash+1,comp.length()-1);
            if(!VALID_CLASS.matcher(fullCls).matches() || fullCls.equals(p)) continue;
            String lowCls=fullCls.toLowerCase(Locale.ROOT);
            if(icon.equals(globalClsOwners.get(lowCls))) {
                clsDeclarersLower.computeIfAbsent(lowCls,k->new HashSet<>()).add(p.toLowerCase(Locale.ROOT));
            }
        }
        Map<String,List<Map.Entry<String,String>>> byPkg=new HashMap<>();
        for(Map.Entry<String,String> entry:items.entrySet()) {
            String comp=entry.getKey();
            if(!comp.startsWith("ComponentInfo{") || !comp.endsWith("}")) continue;
            String p=pkg(comp);
            if(!multiPkgs.contains(p)) continue;
            if(normalizedVisible!=null && !normalizedVisible.contains(comp)
                    && !(installedPackages!=null && !visiblePkgs.contains(p) && installedPackages.contains(p))) continue;
            byPkg.computeIfAbsent(p,k->new ArrayList<>()).add(entry);
        }
        for(String p:multiPkgs) {
            List<Map.Entry<String,String>> list=byPkg.get(p);
            if(list==null || list.isEmpty()) {
                conflicts.add(p);
                continue;
            }
            int added=0;
            boolean preferDialer=isDialerPackage(p);
            String fallback=null;
            String secondaryFallback=null;
            for(Map.Entry<String,String> entry:list) {
                String icon=entry.getValue();
                if(icon==null || icon.isEmpty()) continue;
                String comp=entry.getKey();
                int slash=comp.indexOf('/');
                String fullCls=comp.substring(slash+1,comp.length()-1);
                if(!VALID_CLASS.matcher(fullCls).matches() || fullCls.equals(p)) continue;
                String lowCls=fullCls.toLowerCase(Locale.ROOT);
                if(canEmitActivityKey(p,fullCls,icon,globalClsOwners,clsDeclarersLower,knownPkgIconsLower)
                        && existingLower.add(lowCls)) {
                    result.put(fullCls,icon);
                    added++;
                }
                boolean skipForFallback=partialManualPkgs.contains(p) && manualItems.containsKey(comp);
                if(!skipForFallback) {
                    if(preferDialer) {
                        if(fallback==null && isDialerActivity(fullCls)) fallback=icon;
                    } else if(!isDialerActivity(fullCls)) {
                        if(!isSecondaryShortcutActivity(fullCls)) {
                            if(fallback==null) fallback=icon;
                        } else if(secondaryFallback==null) {
                            secondaryFallback=icon;
                        }
                    }
                }
            }
            if(fallback==null) fallback=secondaryFallback;
            String manualIcon=manual.get(p);
            String pkgFallback=(!partialManualPkgs.contains(p) && manualIcon!=null && !manualIcon.isEmpty())
                    ?manualIcon:fallback;
            if(pkgFallback!=null && !result.containsKey(p)) {
                result.put(p,pkgFallback);
                added++;
            }
            if(added==0) {
                conflicts.add(p);
            }
        }
        if(!manualItems.isEmpty()) {
            for(Map.Entry<String,String> entry:manualItems.entrySet()) {
                String comp=entry.getKey(), icon=entry.getValue();
                if(icon==null || icon.isEmpty()) continue;
                if(!comp.startsWith("ComponentInfo{") || !comp.endsWith("}")) continue;
                if(normalizedVisible!=null && !normalizedVisible.contains(comp)) continue;
                String p=pkg(comp);
                if(!multiPkgs.contains(p) && !"".equals(manual.get(p))) continue;
                int slash=comp.indexOf('/');
                String fullCls=comp.substring(slash+1,comp.length()-1);
                if(!VALID_CLASS.matcher(fullCls).matches() || fullCls.equals(p)) continue;
                String lowCls=fullCls.toLowerCase(Locale.ROOT);
                if(canEmitActivityKey(p,fullCls,icon,globalClsOwners,clsDeclarersLower,knownPkgIconsLower)
                        && existingLower.add(lowCls)) {
                    result.put(fullCls,icon);
                }
            }
        }
        return result;
    }

    /** Return true if name matches a known shared SDK, engine, or multi-app template activity class/prefix. */
    public static boolean isSharedSdkActivityName(String name) {
        if(name==null || name.isEmpty()) return false;
        String low=name.toLowerCase(Locale.ROOT);
        for(String entry:SHARED_SDK_ACTIVITY_PREFIXES) {
            if(entry.endsWith(".")) {
                if(low.startsWith(entry)) return true;
            } else {
                if(low.equals(entry)) return true;
            }
        }
        return false;
    }

    /** Return false for short/obfuscated names or known shared SDK/engine activity prefixes. */
    public static boolean isSafeActivityClassName(String fullCls) {
        if(fullCls==null || fullCls.isEmpty() || !VALID_CLASS.matcher(fullCls).matches()) return false;
        int firstDot=fullCls.indexOf('.');
        if(firstDot<=0 || fullCls.indexOf('.',firstDot+1)<=firstDot) return false;
        return !isSharedSdkActivityName(fullCls);
    }

    public static boolean canEmitActivityKey(
            String pkg, String fullCls, String icon,
            Map<String,String> globalClsOwners,
            Map<String,Set<String>> clsDeclarersLower,
            Map<String,String> knownPkgIconsLower) {
        if(fullCls.equals(pkg) || !isSafeActivityClassName(fullCls)) return false;
        String lowCls=fullCls.toLowerCase(Locale.ROOT);
        if(!icon.equals(globalClsOwners.get(lowCls))) return false;
        String lowPkg=pkg.toLowerCase(Locale.ROOT);
        if(!lowCls.startsWith(lowPkg+".")) {
            int dot=lowCls.lastIndexOf('.');
            while(dot>0) {
                String cand=lowCls.substring(0,dot);
                if(cand.indexOf('.')<=0) break;
                if(knownPkgIconsLower.containsKey(cand) && !cand.equals(lowPkg)) {
                    Set<String> declarers=clsDeclarersLower.get(lowCls);
                    boolean candDeclaresSame=declarers!=null && declarers.contains(cand);
                    boolean samePkgIcon=icon.equals(knownPkgIconsLower.get(cand));
                    if(!candDeclaresSame && !samePkgIcon) return false;
                }
                dot=cand.lastIndexOf('.');
            }
        }
        return true;
    }

    private void recordUnadaptedClassOwners(Set<String> components, Map<String,String> globalClsOwners) {
        for(String comp:components) {
            if(items.containsKey(comp)) continue;
            if(!comp.startsWith("ComponentInfo{") || !comp.endsWith("}")) continue;
            String p=pkg(comp);
            int slash=comp.indexOf('/');
            String fullCls=comp.substring(slash+1,comp.length()-1);
            if(!VALID_CLASS.matcher(fullCls).matches() || fullCls.equals(p)) continue;
            globalClsOwners.merge(fullCls.toLowerCase(Locale.ROOT),"\0unadapted:"+p,PackMapping::agree);
        }
    }

    /** Return true if emitting fullCls as an Activity key could collide, hijack another package, or is unsafe. */
    public boolean isActivityClassUsedByOtherPackage(String pkg, String fullCls) {
        if(!isSafeActivityClassName(fullCls)) return true;
        Map<String,String> owners=activityClassPkgOwners;
        Set<String> knownPkgs=knownPackagesLower;
        if(owners==null || knownPkgs==null) {
            owners=new HashMap<>();
            knownPkgs=new HashSet<>();
            for(String comp:items.keySet()) {
                recordActivityClassPkg(comp,owners);
                if(comp.startsWith("ComponentInfo{") && comp.endsWith("}")) {
                    knownPkgs.add(pkg(comp).toLowerCase(Locale.ROOT));
                }
            }
            for(String p:packages.keySet()) knownPkgs.add(p.toLowerCase(Locale.ROOT));
            for(String comp:installedComponents) {
                recordActivityClassPkg(comp,owners);
                if(comp.startsWith("ComponentInfo{") && comp.endsWith("}")) {
                    knownPkgs.add(pkg(comp).toLowerCase(Locale.ROOT));
                }
            }
            activityClassPkgOwners=owners;
            knownPackagesLower=knownPkgs;
        }
        String lowCls=fullCls.toLowerCase(Locale.ROOT);
        String owner=owners.get(lowCls);
        if(owner!=null && !owner.equals(pkg)) return true;
        String lowPkg=pkg==null?"":pkg.toLowerCase(Locale.ROOT);
        if(!lowCls.startsWith(lowPkg+".")) {
            int dot=lowCls.lastIndexOf('.');
            while(dot>0) {
                String cand=lowCls.substring(0,dot);
                if(cand.indexOf('.')<=0) break;
                if(knownPkgs.contains(cand) && !cand.equals(lowPkg)) return true;
                dot=cand.lastIndexOf('.');
            }
        }
        return false;
    }

    private static void recordActivityClassPkg(String comp, Map<String,String> owners) {
        if(!comp.startsWith("ComponentInfo{") || !comp.endsWith("}")) return;
        String p=pkg(comp);
        int slash=comp.indexOf('/');
        String fullCls=comp.substring(slash+1,comp.length()-1);
        if(!VALID_CLASS.matcher(fullCls).matches() || fullCls.equals(p)) return;
        owners.merge(fullCls.toLowerCase(Locale.ROOT),p,PackMapping::agree);
    }

    public Set<String> packageKeys() {
        return Collections.unmodifiableSet(unique.keySet());
    }

    private static boolean isDialerPackage(String pkg) {
        return pkg.equals("com.android.dialer") || pkg.endsWith(".dialer") || pkg.endsWith(".phone");
    }

    private static boolean isDialerActivity(String fullCls) {
        int dot=fullCls.lastIndexOf('.');
        String simple=(dot>=0?fullCls.substring(dot+1):fullCls).toLowerCase(Locale.ROOT);
        return simple.contains("dial") || simple.contains("phone")
                || simple.contains("call") || simple.contains("twelvekey");
    }

    private static boolean isSecondaryShortcutActivity(String fullCls) {
        String low=fullCls.toLowerCase(Locale.ROOT);
        if(low.contains(".packet.")) return true;
        int dot=low.lastIndexOf('.');
        String simple=dot>=0?low.substring(dot+1):low;
        return simple.endsWith("shortcutactivity");
    }

    public Set<String> autoMatched() { return Collections.unmodifiableSet(autoMatched); }

    /** Keep only mappings relevant to installed launcher components and explicit user choices. */
    public void filterToInstalled(Set<String> installed, Set<String> explicitChoices) throws IOException {
        Set<String> keepComponents=new HashSet<>();
        Set<String> keepPackages=new HashSet<>();
        if(installed!=null) {
            for(String flat:installed) {
                if(flat==null || flat.isEmpty()) continue;
                String comp=normalizeOrNull(flat);
                if(comp==null) continue;
                keepComponents.add(comp);
                keepPackages.add(pkg(comp));
            }
        }
        if(explicitChoices!=null) {
            for(String flat:explicitChoices) {
                if(flat==null || flat.isEmpty()) continue;
                String comp=normalize(flat);
                keepComponents.add(comp);
                keepPackages.add(pkg(comp));
            }
        }
        items.keySet().retainAll(keepComponents);
        calendars.keySet().retainAll(keepComponents);
        packages.keySet().retainAll(keepPackages);
        activityClassPkgOwners=null;
        knownPackagesLower=null;
        cachedRoot=null;
    }

    /** Return all drawable names referenced by active items, packages, calendars, and toast_self. */
    public Set<String> usedDrawables() {
        Set<String> used=new java.util.LinkedHashSet<>();
        for(String v:items.values()) if(v!=null && !v.isEmpty()) used.add(v);
        for(String v:packages.values()) if(v!=null && !v.isEmpty()) used.add(v);
        for(String prefix:calendars.values()) {
            if(prefix==null || prefix.isEmpty()) continue;
            for(int d=1;d<=31;d++) used.add(prefix+d);
        }
        used.add("toast_self");
        return used;
    }

    public String drawableFor(String flat) {
        String component=normalizeOrNull(flat);
        return component==null?null:items.get(component);
    }

    private static void append(BinaryXmlWriter.Element target,String tag,String first,String second,
            Map<String,String> records) {
        for(Map.Entry<String,String> e:records.entrySet())
            target.child(new BinaryXmlWriter.Element(tag).attr(first,e.getKey()).attr(second,e.getValue()));
    }

    /** Configure optional launcher mask layers and scale factor in appfilter.xml. */
    public void setIconMask(String back, String mask, String upon, String scaleFactor) {
        this.iconBack=(back!=null && !back.isEmpty())?back:null;
        this.iconMask=(mask!=null && !mask.isEmpty())?mask:null;
        this.iconUpon=(upon!=null && !upon.isEmpty())?upon:null;
        this.scaleOverride=(scaleFactor!=null && !scaleFactor.isEmpty())?scaleFactor:null;
        cachedRoot=null;
    }

    /** Return true if the component is already mapped via item, calendar, or package rules. */
    public boolean isMapped(String flatComponent) {
        String component=normalizeOrNull(flatComponent);
        if(component==null) return false;
        return items.containsKey(component) || calendars.containsKey(component) || packages.containsKey(pkg(component));
    }

    /** Add a fallback component mapping without overriding any existing adapted or user-chosen rule. */
    public boolean addFallbackItem(String flatComponent, String drawable) {
        String component=normalizeOrNull(flatComponent);
        if(component==null || drawable==null || drawable.isEmpty()) return false;
        if(isMapped(component)) return false;
        items.put(component,drawable);
        activityClassPkgOwners=null;
        knownPackagesLower=null;
        cachedRoot=null;
        return true;
    }

    private BinaryXmlWriter.Element root() {
        if(cachedRoot!=null) return cachedRoot;
        BinaryXmlWriter.Element built=new BinaryXmlWriter.Element("resources");
        if(iconBack!=null)
            built.child(new BinaryXmlWriter.Element("iconback").attr("img1",iconBack));
        if(iconMask!=null)
            built.child(new BinaryXmlWriter.Element("iconmask").attr("img1",iconMask));
        if(iconUpon!=null)
            built.child(new BinaryXmlWriter.Element("iconupon").attr("img1",iconUpon));
        if(scaleOverride!=null) {
            built.child(new BinaryXmlWriter.Element("scale").attr("factor",scaleOverride));
        } else {
            for(String factor:scales)
                built.child(new BinaryXmlWriter.Element("scale").attr("factor",factor));
        }
        append(built,"item","component","drawable",items);
        append(built,"package","name","drawable",packages);
        append(built,"calendar","component","prefix",calendars);
        cachedRoot=built;
        return built;
    }

    public byte[] binaryXml() throws IOException { return BinaryXmlWriter.encode(root()); }

    /** Encode a filtered drawable.xml resource table for device-only custom APKs. */
    public static byte[] drawableBinaryXml(Iterable<String> names) throws IOException {
        BinaryXmlWriter.Element built=new BinaryXmlWriter.Element("resources");
        for(String name:names)
            built.child(new BinaryXmlWriter.Element("item").attr("drawable",name));
        return BinaryXmlWriter.encode(built);
    }

    public static byte[] drawableTextXml(Iterable<String> names) {
        StringBuilder out=new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n");
        for(String name:names)
            out.append("    <item drawable=\"").append(escapeXml(name)).append("\" />\n");
        return out.append("</resources>\n").toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String escapeXml(String raw) {
        StringBuilder sb=new StringBuilder(raw.length());
        for(int i=0;i<raw.length();i++) {
            char c=raw.charAt(i);
            if(c<0x20 && c!='\t' && c!='\n' && c!='\r') continue;
            switch(c) {
                case '&': sb.append("&amp;"); break;
                case '"': sb.append("&quot;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    public byte[] textXml() {
        BinaryXmlWriter.Element r=root();
        StringBuilder out=new StringBuilder(r.children.size()*110+64);
        out.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n");
        for(BinaryXmlWriter.Element child:r.children) {
            out.append("    <").append(child.tag);
            for(BinaryXmlWriter.Attr a:child.attrs) {
                out.append(' ').append(a.name).append("=\"").append(escapeXml(a.value)).append('"');
            }
            out.append(" />\n");
        }
        return out.append("</resources>\n").toString().getBytes(StandardCharsets.UTF_8);
    }
}
