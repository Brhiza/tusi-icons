package com.alice.toast;
import iconkit.PackMapping;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Build the custom APK without loading the entire image library into memory. */
public final class PackWriter {
    static final int LOCAL_ICON_LIMIT=512;
    private static final String DRAWABLE="res/drawable-nodpi-v4/";
    private static final byte[] TEMPLATE_MAGIC={'T','P','L','1'};
    private final Map<String,String> images=new LinkedHashMap<>(), originals=new HashMap<>(),
            aliasToBase=new HashMap<>(), localOriginKeys=new HashMap<>(), activePreferred=new HashMap<>();
    private final Map<String,RegionSeries.Spec> regionSpecs=new HashMap<>(), regionSlots=new HashMap<>();

    public interface RegionRenderer {
        void render(String baseDrawableId, InputStream baseStream, String badge,
                    String selKey, Transform transform, OutputStream out) throws IOException;
    }

    public interface UnadaptedRenderer {
        boolean render(String flatComponent, OutputStream out) throws IOException;
    }

    /** Optional launcher mask layers and on-device unadapted icon renderer for custom APKs. */
    public static final class MaskSpec {
        final byte[] backPng;
        final byte[] maskPng;
        final byte[] uponPng;
        final String scaleFactor;
        final Set<String> unadaptedComponents;
        final UnadaptedRenderer unadaptedRenderer;

        MaskSpec(byte[] backPng, byte[] maskPng, byte[] uponPng, String scaleFactor,
                 Set<String> unadaptedComponents, UnadaptedRenderer unadaptedRenderer) {
            this.backPng=backPng;
            this.maskPng=maskPng;
            this.uponPng=uponPng;
            this.scaleFactor=scaleFactor;
            this.unadaptedComponents=unadaptedComponents;
            this.unadaptedRenderer=unadaptedRenderer;
        }

        boolean hasStaticLayers() {
            return (backPng!=null && backPng.length>0)
                    || (maskPng!=null && maskPng.length>0)
                    || (uponPng!=null && uponPng.length>0);
        }

        boolean hasLocalRenderer() {
            return unadaptedRenderer!=null && unadaptedComponents!=null && !unadaptedComponents.isEmpty();
        }
    }

    private final PackMapping.Labels labels;

    PackWriter() { this(new PackMapping.Labels()); }
    PackWriter(PackMapping.Labels labels) { this.labels=labels; }

    private static InputStream open(ZipFile source,String path) throws IOException {
        ZipEntry entry=source.getEntry(path);
        if(entry==null) throw new IOException("图标库不完整，请重新安装吐司");
        return source.getInputStream(entry);
    }

    private static String smartisanPath(ZipFile source,String ref) {
        String webp="assets/smartisan/"+ref+".webp";
        if(source.getEntry(webp)!=null) return webp;
        String png="assets/smartisan/"+ref+".png";
        return source.getEntry(png)!=null?png:null;
    }

    private void readCatalog(ZipFile source,String table) throws IOException {
        boolean isAliases=table.endsWith("aliases.tsv");
        boolean isVariants=table.endsWith("official-variants.tsv");
        boolean isPreferred=table.endsWith("official-preferred.tsv");
        ZipEntry entry=source.getEntry(table);
        if(entry==null) {
            if(isVariants || isPreferred) return;
            throw new IOException("图标库不完整，请重新安装吐司");
        }
        try(BufferedReader rows=new BufferedReader(new InputStreamReader(source.getInputStream(entry), StandardCharsets.UTF_8))) {
            String line;
            while((line=rows.readLine())!=null) {
                if(line.isEmpty()) continue;
                String[] fields=line.split("\t",-1);
                if(fields.length==2) {
                    if(smartisanPath(source,fields[1])!=null) {
                        originals.put(fields[0],fields[1]);
                    }
                    continue;
                }
                if(isVariants) {
                    if(fields.length<5) continue;
                    String ref=fields[4];
                    String smPath=smartisanPath(source,ref);
                    if(smPath!=null) {
                        images.put(ref,smPath);
                    }
                    continue;
                }
                labels.readRow(fields);
                String id=fields[0], original=fields[fields.length-1];
                if(isAliases && fields.length==3) {
                    aliasToBase.put(id,fields[1]);
                    String smPath=original.isEmpty()?null:smartisanPath(source,original);
                    if(smPath!=null) {
                        images.put(original,smPath);
                        originals.put(id,original);
                    }
                    continue;
                }
                String webp=DRAWABLE+id+".webp";
                images.put(id,source.getEntry(webp)!=null?webp:DRAWABLE+id+".png");
                String smPath=original.isEmpty()?null:smartisanPath(source,original);
                if(smPath!=null) {
                    images.put(original,smPath);
                    originals.put(id,original);
                }
            }
        }
    }

    private String resolvePath(String key) {
        String direct=images.get(key);
        if(direct!=null) return direct;
        String base=aliasToBase.get(key);
        return base==null?null:images.get(base);
    }

    private Map<String,String> resolve(Map<String,String> choices,File localDirectory,Map<String,File> local)
            throws IOException {
        Map<String,String> result=new LinkedHashMap<>();
        for(Map.Entry<String,String> e:choices.entrySet()) {
            String key=e.getValue();
            if(key!=null && key.matches("u/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
                if(localDirectory==null || local.size()>=LOCAL_ICON_LIMIT)
                    throw new IOException("无法导出自选导入图，请检查导入数量");
                File file=new File(localDirectory,key.substring(2)+".png");
                if(!file.isFile() || file.length()<1 || file.length()>1024*1024)
                    throw new IOException("自选导入图不可用，请重新选择");
                String name="toast_local_"+local.size();
                local.put(name,file);
                localOriginKeys.put(name,key);
                result.put(e.getKey(),name);
                continue;
            }
            String id=(key==null || key.length()<2)?null:key.substring(2);
            String path=id==null?null:resolvePath(id);
            boolean validPrefix=key!=null && (key.startsWith("s/") || key.startsWith("t/") || key.startsWith("r/"));
            boolean prefixMatches=path!=null && (
                    (key.startsWith("s/") && path.startsWith("assets/smartisan/"))
                    || (key.startsWith("r/") && path.startsWith("assets/series/"))
                    || (key.startsWith("t/") && path.startsWith(DRAWABLE)));
            if(!validPrefix || !prefixMatches)
                throw new IOException("自选图标已移除，请重新选择");
            result.put(e.getKey(),id);
        }
        return result;
    }

    PackMapping prepare(ZipFile source,boolean useOriginals,Map<String,String> choices,
                        Set<String> installed,File localDirectory,Map<String,File> local) throws Exception {
        return prepare(source,useOriginals,java.util.Collections.emptyMap(),choices,installed,localDirectory,local);
    }

    PackMapping prepare(ZipFile source,boolean useOriginals,Map<String,String> seriesOverrides,
                        Map<String,String> choices,Set<String> installed,File localDirectory,
                        Map<String,File> local) throws Exception {
        return prepare(source,useOriginals,seriesOverrides,choices,installed,localDirectory,local,false);
    }

    private PackMapping prepare(ZipFile source,boolean useOriginals,Map<String,String> seriesOverrides,
                        Map<String,String> choices,Set<String> installed,File localDirectory,
                        Map<String,File> local,boolean allocateRegionSlots) throws Exception {
        return prepare(source,useOriginals,seriesOverrides,choices,installed,localDirectory,local,allocateRegionSlots,false);
    }

    private PackMapping prepare(ZipFile source,boolean useOriginals,Map<String,String> seriesOverrides,
                        Map<String,String> choices,Set<String> installed,File localDirectory,
                        Map<String,File> local,boolean allocateRegionSlots,boolean deviceOnly) throws Exception {
        readCatalog(source,"assets/catalog.tsv");
        readCatalog(source,"assets/aliases.tsv");
        readCatalog(source,"assets/official-variants.tsv");
        readCatalog(source,"assets/official-preferred.tsv");
        try(InputStream in=open(source,"assets/launcher-labels.tsv")) {
            labels.readAlternates(in);
        }
        ZipEntry seriesEntry=source.getEntry("assets/series-icons.tsv");
        if(seriesEntry!=null) {
            try(BufferedReader rows=new BufferedReader(new InputStreamReader(source.getInputStream(seriesEntry), StandardCharsets.UTF_8))) {
                String line;
                while((line=rows.readLine())!=null) {
                    if(line.isEmpty() || line.startsWith("#")) continue;
                    String[] fields=line.split("\t",-1);
                    if(fields.length!=4) continue;
                    String targetId=fields[3].trim();
                    if(targetId.isEmpty() || images.containsKey(targetId)) continue;
                    String webp="assets/series/"+targetId+".webp";
                    String png="assets/series/"+targetId+".png";
                    if(source.getEntry(webp)!=null) images.put(targetId,webp);
                    else if(source.getEntry(png)!=null) images.put(targetId,png);
                }
            }
        }
        // Register build-time synthesized calendar_d1..31 drawables absent from catalog.tsv.
        for(int day=1;day<=31;day++) {
            String id="calendar_d"+day;
            if(images.containsKey(id)) continue;
            String webp=DRAWABLE+id+".webp";
            String png=DRAWABLE+id+".png";
            if(source.getEntry(webp)!=null) images.put(id,webp);
            else if(source.getEntry(png)!=null) images.put(id,png);
        }
        Map<String,String> resolvedChoices=resolve(choices,localDirectory,local);
        regionSpecs.clear();
        regionSlots.clear();
        Map<String,String> preferred=new HashMap<>();
        if(useOriginals) preferred.putAll(originals);
        if(seriesOverrides!=null && !seriesOverrides.isEmpty()) {
            // First apply standard (non-synthetic) series overrides so alias resolution uses updated targets.
            for(Map.Entry<String,String> e:seriesOverrides.entrySet()) {
                String iconId=e.getKey(), targetId=e.getValue();
                if(iconId==null || targetId==null || RegionSeries.parseSynthetic(targetId)!=null) continue;
                if(resolvePath(targetId)==null) continue;
                preferred.keySet().removeIf(k->k.equals(iconId) || k.endsWith("/"+iconId));
                preferred.put(iconId,targetId);
            }
            for(Map.Entry<String,String> a:aliasToBase.entrySet()) {
                String targetId=seriesOverrides.get(a.getValue());
                if(targetId!=null && RegionSeries.parseSynthetic(targetId)==null && resolvePath(targetId)!=null) {
                    String aliasId=a.getKey();
                    preferred.keySet().removeIf(k->k.equals(aliasId) || k.endsWith("/"+aliasId));
                    preferred.put(aliasId,targetId);
                }
            }
            // Then apply per-package synthetic region overrides (e.g. pkg/baseIconId -> region_base__u<hex>).
            Set<String> allowedRegionPkgs=null;
            if(deviceOnly) {
                allowedRegionPkgs=new java.util.HashSet<>();
                if(installed!=null) for(String flat:installed) {
                    if(flat==null || flat.isEmpty()) continue;
                    String c=flat.startsWith("ComponentInfo{") && flat.endsWith("}")
                            ? flat.substring(14,flat.length()-1) : flat;
                    int sl=c.indexOf('/');
                    if(sl>0) allowedRegionPkgs.add(c.substring(0,sl));
                }
                if(choices!=null) for(String flat:choices.keySet()) {
                    if(flat==null || flat.isEmpty()) continue;
                    String c=flat.startsWith("ComponentInfo{") && flat.endsWith("}")
                            ? flat.substring(14,flat.length()-1) : flat;
                    int sl=c.indexOf('/');
                    if(sl>0) allowedRegionPkgs.add(c.substring(0,sl));
                }
            }
            int nextSlot=local.size();
            Map<String,String> synthToSlot=new HashMap<>();
            for(Map.Entry<String,String> e:seriesOverrides.entrySet()) {
                String keyName=e.getKey(), targetId=e.getValue();
                RegionSeries.Spec spec=RegionSeries.parseSynthetic(targetId);
                if(keyName==null || spec==null || resolvePath(spec.baseDrawableId)==null) continue;
                int slash=keyName.indexOf('/');
                if(allowedRegionPkgs!=null && slash>0 && !allowedRegionPkgs.contains(keyName.substring(0,slash))) {
                    continue;
                }
                regionSpecs.put(targetId,spec);
                String targetVal;
                if(allocateRegionSlots) {
                    String slot=synthToSlot.get(targetId);
                    if(slot==null) {
                        if(nextSlot>=LOCAL_ICON_LIMIT) continue;
                        slot="toast_local_"+(nextSlot++);
                        synthToSlot.put(targetId,slot);
                        regionSlots.put(slot,spec);
                        localOriginKeys.put(slot,"r/"+targetId);
                    }
                    targetVal=slot;
                } else {
                    targetVal=targetId;
                }
                preferred.put(keyName,targetVal);
                if(slash>0) {
                    String pkg=keyName.substring(0,slash), baseId=keyName.substring(slash+1);
                    for(Map.Entry<String,String> a:aliasToBase.entrySet()) {
                        if(baseId.equals(a.getValue())) preferred.put(pkg+"/"+a.getKey(),targetVal);
                    }
                }
            }
        }
        activePreferred.clear();
        activePreferred.putAll(preferred);
        try(InputStream stream=open(source,"assets/appfilter.xml")) {
            return new PackMapping(stream,preferred,resolvedChoices,installed,labels);
        }
    }

    String availableDrawable(String id) {
        if(id==null || id.isEmpty()) return null;
        String mapped=activePreferred.getOrDefault(id,id);
        if(resolvePath(mapped)!=null) return mapped;
        return resolvePath(id)!=null?id:null;
    }

    InputStream image(ZipFile source,String key) throws IOException {
        String path=resolvePath(key);
        if(path==null) throw new IOException("无法找到图标，请重新选择");
        return open(source,path);
    }

    String selectionKey(String key) {
        String localKey=localOriginKeys.get(key);
        if(localKey!=null) return localKey;
        if(regionSpecs.containsKey(key) || RegionSeries.parseSynthetic(key)!=null) return "r/"+key;
        String path=resolvePath(key);
        if(path==null) return "u/"+key;
        if(path.startsWith(DRAWABLE)) return "t/"+key;
        if(path.startsWith("assets/series/")) return "r/"+key;
        return "s/"+key;
    }

    private static final class CountingOutputStream extends FilterOutputStream {
        long count;
        CountingOutputStream(OutputStream out) { super(out); }
        @Override public void write(int b) throws IOException { out.write(b); count++; }
        @Override public void write(byte[] b,int off,int len) throws IOException { out.write(b,off,len); count+=len; }
    }

    private static void entry(ZipOutputStream out,CountingOutputStream counter,String name,byte[] data) throws IOException {
        ZipEntry e=new ZipEntry(name);
        if(name.equals("resources.arsc")) {
            // Explicitly ensure 4-byte alignment of resources.arsc data payload.
            CRC32 crc=new CRC32();
            crc.update(data);
            e.setMethod(ZipEntry.STORED);
            e.setSize(data.length);
            e.setCompressedSize(data.length);
            e.setCrc(crc.getValue());
            long nameBytes=name.getBytes(StandardCharsets.UTF_8).length;
            long headerSize=30L+nameBytes;
            int rem=(int)((counter.count+headerSize)%4L);
            if(rem!=0) {
                int dataLen=4-rem;
                byte[] extra=new byte[4+dataLen];
                extra[0]=0x35;
                extra[1]=(byte)0xD9;
                extra[2]=(byte)(dataLen & 0xFF);
                extra[3]=(byte)((dataLen >>> 8) & 0xFF);
                e.setExtra(extra);
            }
        }
        out.putNextEntry(e);
        out.write(data);
        out.closeEntry();
    }

    private static byte[] bytes(InputStream in) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[16384];
        int n;
        while((n=in.read(buf))!=-1) out.write(buf,0,n);
        return out.toByteArray();
    }

    private static void checkCancel(AtomicBoolean cancelled) throws InterruptedIOException {
        if(cancelled!=null && cancelled.get()) throw new InterruptedIOException("已取消导出");
    }

    private String pickDynamicSelKey(Map<String,String> icons,Transform transform,String... pkgs) {
        String first=null;
        for(String pkg:pkgs) {
            String drawableId=icons.get(pkg);
            if(drawableId==null) continue;
            String sel=selectionKey(drawableId);
            if(sel==null) continue;
            if(transform!=null && transform.hasDynamicOverride(sel)) return sel;
            if(first==null) first=sel;
        }
        return first;
    }

    private static void copyTemplateEntries(InputStream raw,ZipOutputStream out,CountingOutputStream counter,
            byte[][] placeholderOut,int[] placeholderCountOut) throws IOException {
        byte[] magic=new byte[TEMPLATE_MAGIC.length];
        for(int offset=0;offset<magic.length;) {
            int n=raw.read(magic,offset,magic.length-offset);
            if(n<0) throw new IOException("自选模板已损坏，请重新安装吐司");
            offset+=n;
        }
        if(!Arrays.equals(magic,TEMPLATE_MAGIC)) throw new IOException("自选模板格式无效，请重新安装吐司");
        Inflater inflater=new Inflater(true);
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new InflaterInputStream(raw,inflater),16384))) {
            int count=in.readInt();
            if(count<1 || count>64) throw new IOException("自选模板条目数异常");
            for(int i=0;i<count;i++) {
                int nameLen=in.readUnsignedShort();
                byte[] nameBytes=new byte[nameLen];
                in.readFully(nameBytes);
                String path=new String(nameBytes,StandardCharsets.UTF_8);
                int dataLen=in.readInt();
                if(dataLen<0 || dataLen>32*1024*1024) throw new IOException("自选模板条目大小异常");
                byte[] data=new byte[dataLen];
                in.readFully(data);
                entry(out,counter,path,data);
            }
            int placeholders=in.readInt();
            int placeholderLen=in.readInt();
            if(placeholders<0 || placeholders>LOCAL_ICON_LIMIT || placeholderLen<1 || placeholderLen>1024*1024)
                throw new IOException("自选占位图信息异常");
            byte[] placeholder=new byte[placeholderLen];
            in.readFully(placeholder);
            placeholderOut[0]=placeholder;
            placeholderCountOut[0]=placeholders;
        } finally {
            inflater.end();
        }
    }

    private static boolean isSlotCustomized(Map<String,String> choices, String... pkgs) {
        if (choices == null || choices.isEmpty()) return false;
        Set<String> targetSet = new java.util.HashSet<>(Arrays.asList(pkgs));
        for (String flat : choices.keySet()) {
            if (flat == null) continue;
            int slash = flat.indexOf('/');
            String pkg = slash > 0 ? flat.substring(0, slash) : flat;
            if (targetSet.contains(pkg)) return true;
        }
        return false;
    }

    private static boolean isSlotInstalled(Set<String> installed, String... pkgs) {
        if (installed == null || installed.isEmpty()) return false;
        Set<String> targetSet = new java.util.HashSet<>(Arrays.asList(pkgs));
        for (String flat : installed) {
            if (flat == null) continue;
            int slash = flat.indexOf('/');
            String pkg = slash > 0 ? flat.substring(0, slash) : flat;
            if (targetSet.contains(pkg)) return true;
        }
        return false;
    }

    private static String cleanWeatherAssetPath(String drawableEntryName) {
        if (drawableEntryName == null) return null;
        String base = drawableEntryName;
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        switch (base) {
            case "ic_dynamic_weather_sunny": return "assets/dynamic/weather_sunny.png";
            case "ic_dynamic_weather_cloudy": return "assets/dynamic/weather_cloudy.png";
            case "ic_dynamic_weather_overcast": return "assets/dynamic/weather_overcast.png";
            case "ic_dynamic_weather_rain": return "assets/dynamic/weather_rain.png";
            case "ic_dynamic_weather_downpour": return "assets/dynamic/weather_heavy_rain.png";
            case "ic_dynamic_weather_snow": return "assets/dynamic/weather_snow.png";
            case "ic_dynamic_weather_thundershower": return "assets/dynamic/weather_thunder.png";
            case "ic_dynamic_weather_fog": return "assets/dynamic/weather_fog.png";
            case "ic_dynamic_weather_night_clear": return "assets/dynamic/weather_night_clear.png";
            case "ic_dynamic_weather_night_cloudy": return "assets/dynamic/weather_night_cloudy.png";
            default: return null;
        }
    }

    public interface Transform {
        default boolean applies(String key) { return key.startsWith("t/"); }
        void write(InputStream in,OutputStream out) throws IOException;
        default void write(String key,InputStream in,OutputStream out) throws IOException { write(in,out); }
        default boolean supportsWebp() { return false; }
        default boolean alwaysCompress() { return false; }
        default String progressLabel() { return "正在微调并打包"; }
        default void writeWebp(String key,InputStream in,OutputStream out) throws IOException { write(key,in,out); }
        default boolean hasDynamicTransform() { return false; }
        default boolean hasDynamicOverride(String key) { return false; }
        default Transform withDynamicKeys(String calKey,String clkKey,String wthKey) { return this; }
        default byte[] transformDynamicDrawable(String entryName,byte[] rawBytes,byte[] clockDialBytes) throws IOException { return rawBytes; }
        default byte[] transformDynamicDrawable(String entryName,byte[] rawBytes,byte[] clockDialBytes,
                                                byte[] cleanWeatherBytes,byte[] dynamicMetaBytes) throws IOException {
            return transformDynamicDrawable(entryName,rawBytes,clockDialBytes);
        }
        default byte[] transformDynamicXml(String rawXmlName,byte[] xmlBytes) throws IOException { return xmlBytes; }
        default byte[] transformDynamicXml(String rawXmlName,byte[] xmlBytes,boolean weatherProtectedPill) throws IOException {
            return transformDynamicXml(rawXmlName,xmlBytes);
        }
    }

    void build(String apk,File unsigned,boolean useOriginals,Map<String,String> choices,
               Set<String> installed,Consumer<String> progress) throws Exception {
        build(apk,unsigned,useOriginals,choices,installed,progress,null,null,null);
    }

    void build(String apk,File unsigned,boolean useOriginals,Map<String,String> choices,
               Set<String> installed,Consumer<String> progress,Transform transform) throws Exception {
        build(apk,unsigned,useOriginals,choices,installed,progress,transform,null,null);
    }

    void build(String apk,File unsigned,boolean useOriginals,Map<String,String> choices,
               Set<String> installed,Consumer<String> progress,Transform transform,File localDirectory) throws Exception {
        build(apk,unsigned,useOriginals,choices,installed,progress,transform,localDirectory,null);
    }

    void build(String apk,File unsigned,boolean useOriginals,Map<String,String> choices,
               Set<String> installed,Consumer<String> progress,Transform transform,File localDirectory,
               AtomicBoolean cancelled) throws Exception {
        build(apk,unsigned,useOriginals,java.util.Collections.emptyMap(),choices,installed,progress,transform,localDirectory,cancelled);
    }

    void build(String apk,File unsigned,boolean useOriginals,Map<String,String> seriesOverrides,
               Map<String,String> choices,Set<String> installed,Consumer<String> progress,
               Transform transform,File localDirectory,AtomicBoolean cancelled) throws Exception {
        build(apk,unsigned,useOriginals,seriesOverrides,choices,installed,progress,transform,localDirectory,cancelled,false);
    }

    int build(String apk,File unsigned,boolean useOriginals,Map<String,String> seriesOverrides,
              Map<String,String> choices,Set<String> installed,Consumer<String> progress,
              Transform transform,File localDirectory,AtomicBoolean cancelled,boolean deviceOnly) throws Exception {
        return build(apk,unsigned,useOriginals,seriesOverrides,choices,installed,progress,
                transform,localDirectory,cancelled,deviceOnly,null);
    }

    int build(String apk,File unsigned,boolean useOriginals,Map<String,String> seriesOverrides,
              Map<String,String> choices,Set<String> installed,Consumer<String> progress,
              Transform transform,File localDirectory,AtomicBoolean cancelled,boolean deviceOnly,
              RegionRenderer regionRenderer) throws Exception {
        return build(apk,unsigned,useOriginals,seriesOverrides,choices,installed,progress,
                transform,localDirectory,cancelled,deviceOnly,regionRenderer,null);
    }

    int build(String apk,File unsigned,boolean useOriginals,Map<String,String> seriesOverrides,
              Map<String,String> choices,Set<String> installed,Consumer<String> progress,
              Transform transform,File localDirectory,AtomicBoolean cancelled,boolean deviceOnly,
              RegionRenderer regionRenderer,MaskSpec maskSpec) throws Exception {
        Map<String,File> local=new LinkedHashMap<>();
        File parent=unsigned.getParentFile();
        if(parent!=null) parent.mkdirs();
        File tmpUnsigned=File.createTempFile(unsigned.getName()+".",".tmp",parent);
        int totalWritten;
        try {
            try(FileOutputStream fos=new FileOutputStream(tmpUnsigned);
                ZipFile source=new ZipFile(apk);
                CountingOutputStream counter=new CountingOutputStream(new BufferedOutputStream(fos,65536));
                ZipOutputStream out=new ZipOutputStream(counter)) {
                checkCancel(cancelled);
            if(deviceOnly && (installed==null || installed.isEmpty()) && (choices==null || choices.isEmpty()))
                throw new IOException("未读取到本机应用列表，请改选「完整图库」或刷新应用列表后重试");
            PackMapping mapping=prepare(source,useOriginals,seriesOverrides,choices,installed,localDirectory,local,regionRenderer!=null,deviceOnly);
            if(deviceOnly) {
                mapping.filterToInstalled(installed,choices!=null?choices.keySet():java.util.Collections.emptySet());
            }
            // Preserve WebP when no transform is applied or the transform supports lossless WebP output.
            boolean hasWebpTemplate=source.getEntry("assets/custom_webp.dat")!=null;
            boolean packed=hasWebpTemplate && (transform==null || transform.supportsWebp());
            String templateName=packed?"assets/custom_webp.dat":"assets/custom_base.dat";
            byte[][] placeholderHolder=new byte[1][];
            int[] placeholderCount=new int[1];
            out.setLevel(Deflater.DEFAULT_COMPRESSION);
            try(InputStream raw=open(source,templateName)) {
                copyTemplateEntries(raw,out,counter,placeholderHolder,placeholderCount);
            }
            List<Map.Entry<String,String>> allIcons;
            if(deviceOnly) {
                Set<String> used=mapping.usedDrawables();
                Set<String> needed=new java.util.LinkedHashSet<>();
                for(String id:used) {
                    if(images.containsKey(id)) needed.add(id);
                    String base=aliasToBase.get(id);
                    if(base!=null && images.containsKey(base)) needed.add(base);
                }
                allIcons=new ArrayList<>(needed.size());
                for(Map.Entry<String,String> e:images.entrySet()) {
                    if(needed.contains(e.getKey())) allIcons.add(e);
                }
                Set<String> listed=new java.util.LinkedHashSet<>();
                for(String id:needed) {
                    if(!id.startsWith("calendar_d")) listed.add(id);
                }
                listed.addAll(local.keySet());
                listed.addAll(regionSlots.keySet());
                entry(out,counter,"assets/drawable.xml",PackMapping.drawableTextXml(listed));
                entry(out,counter,"res/xml/drawable.xml",PackMapping.drawableBinaryXml(listed));
                try(InputStream in=open(source,"assets/NOTICE.txt")) { entry(out,counter,"assets/NOTICE.txt",bytes(in)); }
            } else {
                for(String path:new String[]{"assets/drawable.xml","res/xml/drawable.xml","assets/NOTICE.txt"}) {
                    try(InputStream in=open(source,path)) { entry(out,counter,path,bytes(in)); }
                }
                allIcons=new ArrayList<>(images.entrySet());
            }
            // PNG and WebP are already compressed. Level 0 avoids recompressing placeholders and icons.
            out.setLevel(0);
            Set<String> writtenUnadaptedSlots=new java.util.HashSet<>();
            int unadaptedWritten=0;
            if(maskSpec!=null && maskSpec.hasLocalRenderer()) {
                int nextSlot=local.size()+regionSlots.size();
                ByteArrayOutputStream rendered=new ByteArrayOutputStream(24576);
                for(String flatComp:maskSpec.unadaptedComponents) {
                    checkCancel(cancelled);
                    if(nextSlot>=placeholderCount[0] || nextSlot>=LOCAL_ICON_LIMIT) break;
                    if(mapping.isMapped(flatComp)) continue;
                    String slotName="toast_local_"+nextSlot;
                    if(local.containsKey(slotName) || regionSlots.containsKey(slotName)) continue;
                    rendered.reset();
                    if(!maskSpec.unadaptedRenderer.render(flatComp,rendered) || rendered.size()==0) continue;
                    if(mapping.addFallbackItem(flatComp,slotName)) {
                        entry(out,counter,DRAWABLE+slotName+".png",rendered.toByteArray());
                        writtenUnadaptedSlots.add(slotName);
                        unadaptedWritten++;
                        nextSlot++;
                    }
                }
            }
            if(maskSpec!=null && maskSpec.hasStaticLayers()) {
                String backName=(maskSpec.backPng!=null && maskSpec.backPng.length>0)?"toast_mask_back":null;
                String cutName=(maskSpec.maskPng!=null && maskSpec.maskPng.length>0)?"toast_mask_cut":null;
                String uponName=(maskSpec.uponPng!=null && maskSpec.uponPng.length>0)?"toast_mask_upon":null;
                mapping.setIconMask(backName,cutName,uponName,maskSpec.scaleFactor);
                entry(out,counter,DRAWABLE+"toast_mask_back.png",backName!=null?maskSpec.backPng:placeholderHolder[0]);
                entry(out,counter,DRAWABLE+"toast_mask_cut.png",cutName!=null?maskSpec.maskPng:placeholderHolder[0]);
                entry(out,counter,DRAWABLE+"toast_mask_upon.png",uponName!=null?maskSpec.uponPng:placeholderHolder[0]);
            } else {
                entry(out,counter,DRAWABLE+"toast_mask_back.png",placeholderHolder[0]);
                entry(out,counter,DRAWABLE+"toast_mask_cut.png",placeholderHolder[0]);
                entry(out,counter,DRAWABLE+"toast_mask_upon.png",placeholderHolder[0]);
            }
            out.setLevel(Deflater.DEFAULT_COMPRESSION);
            entry(out,counter,"assets/appfilter.xml",mapping.textXml());
            entry(out,counter,"res/xml/appfilter.xml",mapping.binaryXml());
            // PNG and WebP are already compressed. Level 0 avoids recompressing placeholders and icons.
            out.setLevel(0);
            try(InputStream launcher=open(source,"res/mipmap-xxhdpi-v4/ic_launcher.png")) {
                entry(out,counter,"res/mipmap-xxhdpi-v4/ic_launcher.png",bytes(launcher));
            }
            // Mirror native ColorOS / OnePlus dynamic icon descriptors & sprites from the host APK when present.
            String[] calPkgs=new String[]{
                    "com.coloros.calendar","com.android.calendar","com.bbk.calendar",
                    "com.xiaomi.calendar","com.huawei.calendar","com.hihonor.calendar"
            };
            String[] clkPkgs=new String[]{
                    "com.coloros.alarmclock","com.android.deskclock","com.android.BBKClock",
                    "com.android.bbkclock","com.miui.deskclock","com.huawei.deskclock","com.hihonor.deskclock"
            };
            String[] wthPkgs=new String[]{
                    "com.coloros.weather2","com.vivo.weather","com.miui.weather2","com.miui.weather",
                    "com.huawei.android.totemweather","com.hihonor.android.totemweather"
            };
            Map<String,String> fullIcons=mapping.themeEntries(null,false,new java.util.HashSet<>());
            String calSel=pickDynamicSelKey(fullIcons,transform,calPkgs);
            String clkSel=pickDynamicSelKey(fullIcons,transform,clkPkgs);
            String wthSel=pickDynamicSelKey(fullIcons,transform,wthPkgs);
            boolean allowCal=!isSlotCustomized(choices,calPkgs)
                    && (!deviceOnly || isSlotInstalled(installed,calPkgs))
                    && !(useOriginals && calSel!=null && calSel.startsWith("s/"));
            boolean allowClk=!isSlotCustomized(choices,clkPkgs)
                    && (!deviceOnly || isSlotInstalled(installed,clkPkgs))
                    && !(useOriginals && clkSel!=null && clkSel.startsWith("s/"));
            boolean allowWth=!isSlotCustomized(choices,wthPkgs)
                    && (!deviceOnly || isSlotInstalled(installed,wthPkgs))
                    && !(useOriginals && wthSel!=null && wthSel.startsWith("s/"));

            boolean dynTransform=transform!=null && transform.hasDynamicTransform();
            Transform dynProfile=transform;
            byte[] clockDialBytes=null;
            byte[] dynamicMetaBytes=null;
            boolean hasCleanWeather=source.getEntry("assets/dynamic/weather_sunny.png")!=null;
            if(dynTransform) {
                dynProfile=transform.withDynamicKeys(calSel,clkSel,wthSel);
                ZipEntry dialEntry=source.getEntry("res/drawable-xxhdpi-v4/ic_dynamic_clock_background.png");
                if(dialEntry!=null) {
                    try(InputStream in=source.getInputStream(dialEntry)) { clockDialBytes=bytes(in); }
                }
                ZipEntry metaEntry=source.getEntry("assets/dynamic/meta.json");
                if(metaEntry!=null) {
                    try(InputStream in=source.getInputStream(metaEntry)) { dynamicMetaBytes=bytes(in); }
                }
            }
            out.setLevel(Deflater.DEFAULT_COMPRESSION);
            if(allowCal) {
                ZipEntry rawEntry=source.getEntry("res/raw/calendar.xml");
                if(rawEntry!=null) {
                    try(InputStream in=source.getInputStream(rawEntry)) {
                        byte[] rawData=bytes(in);
                        if(dynTransform) rawData=dynProfile.transformDynamicXml("res/raw/calendar.xml",rawData,false);
                        entry(out,counter,"res/raw/calendar.xml",rawData);
                    }
                }
            }
            if(allowClk) {
                ZipEntry rawEntry=source.getEntry("res/raw/clock.xml");
                if(rawEntry!=null) {
                    try(InputStream in=source.getInputStream(rawEntry)) {
                        byte[] rawData=bytes(in);
                        if(dynTransform) rawData=dynProfile.transformDynamicXml("res/raw/clock.xml",rawData,false);
                        entry(out,counter,"res/raw/clock.xml",rawData);
                    }
                }
            }
            if(allowWth) {
                ZipEntry rawEntry=source.getEntry("res/raw/weather.xml");
                if(rawEntry!=null) {
                    try(InputStream in=source.getInputStream(rawEntry)) {
                        byte[] rawData=bytes(in);
                        if(dynTransform) rawData=dynProfile.transformDynamicXml("res/raw/weather.xml",rawData,hasCleanWeather);
                        entry(out,counter,"res/raw/weather.xml",rawData);
                    }
                }
            }
            out.setLevel(0);
            java.util.Enumeration<? extends ZipEntry> srcEntries=source.entries();
            while(srcEntries.hasMoreElements()) {
                ZipEntry se=srcEntries.nextElement();
                String sn=se.getName();
                if(sn.startsWith("res/drawable-xxhdpi-v4/ic_dynamic_") && sn.endsWith(".png")
                        && sn.indexOf('/',"res/drawable-xxhdpi-v4/".length())<0) {
                    if(sn.contains("ic_dynamic_calendar") && !allowCal) continue;
                    if(sn.contains("ic_dynamic_clock_") && !allowClk) continue;
                    if(sn.contains("ic_dynamic_weather_") && !allowWth) continue;
                    try(InputStream in=source.getInputStream(se)) {
                        byte[] rawData=bytes(in);
                        if(dynTransform) {
                            byte[] cleanWeather=null;
                            String cleanPath=cleanWeatherAssetPath(sn);
                            if(cleanPath!=null) {
                                ZipEntry cwEntry=source.getEntry(cleanPath);
                                if(cwEntry!=null) {
                                    try(InputStream cwin=source.getInputStream(cwEntry)) { cleanWeather=bytes(cwin); }
                                }
                            }
                            rawData=dynProfile.transformDynamicDrawable(sn,rawData,clockDialBytes,cleanWeather,dynamicMetaBytes);
                        }
                        entry(out,counter,sn,rawData);
                    }
                }
            }
            for(int i=0;i<placeholderCount[0];i++) {
                String slotName="toast_local_"+i;
                if(!local.containsKey(slotName) && !regionSlots.containsKey(slotName) && !writtenUnadaptedSlots.contains(slotName))
                    entry(out,counter,DRAWABLE+slotName+".png",placeholderHolder[0]);
            }
            byte[] buffer=new byte[65536];
            if(regionRenderer!=null) {
                for(Map.Entry<String,RegionSeries.Spec> rSlot:regionSlots.entrySet()) {
                    checkCancel(cancelled);
                    String slotName=rSlot.getKey();
                    RegionSeries.Spec spec=rSlot.getValue();
                    String path=DRAWABLE+slotName+".png";
                    String selKey=selectionKey(slotName);
                    ByteArrayOutputStream rendered=new ByteArrayOutputStream(32768);
                    try(InputStream in=image(source,spec.baseDrawableId)) {
                        regionRenderer.render(spec.baseDrawableId,in,spec.badge,selKey,transform,rendered);
                    }
                    entry(out,counter,path,rendered.toByteArray());
                }
            }
            for(Map.Entry<String,File> icon:local.entrySet()) {
                checkCancel(cancelled);
                String path=DRAWABLE+icon.getKey()+".png";
                String selKey=selectionKey(icon.getKey());
                boolean doFilter=transform!=null && transform.applies(selKey);
                boolean doCompress=transform!=null && transform.alwaysCompress();
                if(doFilter) {
                    out.putNextEntry(new ZipEntry(path));
                    try(InputStream in=new java.io.FileInputStream(icon.getValue())) { transform.write(selKey,in,out); }
                    out.closeEntry();
                } else {
                    byte[] rawData=java.nio.file.Files.readAllBytes(icon.getValue().toPath());
                    byte[] outputData=rawData;
                    if(doCompress) {
                        ByteArrayOutputStream encoded=new ByteArrayOutputStream(rawData.length);
                        try(InputStream in=new java.io.ByteArrayInputStream(rawData)) { transform.write(selKey,in,encoded); }
                        if(encoded.size()>0 && encoded.size()<rawData.length) outputData=encoded.toByteArray();
                    }
                    entry(out,counter,path,outputData);
                }
            }
            if(transform==null) {
                for(int i=0;i<allIcons.size();i++) {
                    checkCancel(cancelled);
                    if(i%50==0) progress.accept("正在打包图标 "+i+" / "+allIcons.size());
                    Map.Entry<String,String> icon=allIcons.get(i);
                    try(InputStream in=open(source,icon.getValue())) {
                        String extension=packed && icon.getValue().endsWith(".webp")?".webp":".png";
                        out.putNextEntry(new ZipEntry(DRAWABLE+icon.getKey()+extension));
                        int n;
                        while((n=in.read(buffer))!=-1) out.write(buffer,0,n);
                        out.closeEntry();
                    }
                }
            } else {
                int workers=Math.min(4,Math.max(2,Runtime.getRuntime().availableProcessors()/2));
                int batchSize=workers*2;
                ExecutorService pool=Executors.newFixedThreadPool(workers);
                List<ZipFile> workerZips=java.util.Collections.synchronizedList(new ArrayList<>());
                ThreadLocal<ZipFile> localZip=new ThreadLocal<>();
                try {
                    for(int start=0;start<allIcons.size();start+=batchSize) {
                        checkCancel(cancelled);
                        progress.accept(transform.progressLabel()+" "+start+" / "+allIcons.size());
                        int end=Math.min(allIcons.size(),start+batchSize);
                        List<Future<byte[]>> pending=new ArrayList<>(end-start);
                        for(int i=start;i<end;i++) {
                            Map.Entry<String,String> icon=allIcons.get(i);
                            final String selKey=selectionKey(icon.getKey());
                            final boolean doFilter=transform.applies(selKey);
                            final boolean doCompress=transform.alwaysCompress();
                            final String entryPath=icon.getValue();
                            final boolean srcWebp=entryPath.endsWith(".webp");
                            pending.add(pool.submit(()->{
                                byte[] rawData;
                                ZipFile wz=localZip.get();
                                if(wz==null) {
                                    wz=new ZipFile(apk);
                                    localZip.set(wz);
                                    workerZips.add(wz);
                                }
                                try(InputStream in=open(wz,entryPath)) { rawData=bytes(in); }
                                if(!doFilter && !doCompress && (packed || !srcWebp)) return rawData;
                                ByteArrayOutputStream encoded=new ByteArrayOutputStream(rawData.length);
                                try(InputStream in=new java.io.ByteArrayInputStream(rawData)) {
                                    if(packed && srcWebp) transform.writeWebp(selKey,in,encoded);
                                    else if(doFilter || doCompress) transform.write(selKey,in,encoded);
                                    else transform.write(null,in,encoded);
                                }
                                byte[] outBytes=encoded.toByteArray();
                                if(!doFilter && (packed || !srcWebp)) {
                                    return outBytes.length>0 && outBytes.length<rawData.length ? outBytes : rawData;
                                }
                                return outBytes;
                            }));
                        }
                        for(int i=start;i<end;i++) {
                            checkCancel(cancelled);
                            Map.Entry<String,String> icon=allIcons.get(i);
                            String ext=(packed && icon.getValue().endsWith(".webp"))?".webp":".png";
                            byte[] data=pending.get(i-start).get();
                            out.putNextEntry(new ZipEntry(DRAWABLE+icon.getKey()+ext));
                            out.write(data);
                            out.closeEntry();
                        }
                    }
                } finally {
                    pool.shutdownNow();
                    try { pool.awaitTermination(5,java.util.concurrent.TimeUnit.SECONDS); }
                    catch(InterruptedException ignored) { Thread.currentThread().interrupt(); }
                    synchronized(workerZips) {
                        for(ZipFile wz:workerZips) {
                            try { wz.close(); } catch(IOException ignored) {}
                        }
                    }
                }
            }
                totalWritten=allIcons.size()+local.size()+regionSlots.size()+unadaptedWritten;
                out.finish();
                counter.flush();
                fos.getFD().sync();
            }
            if(!tmpUnsigned.renameTo(unsigned)) {
                throw new IOException("无法写入未签名安装包："+unsigned.getName());
            }
            return totalWritten;
        } finally {
            if(tmpUnsigned.exists()) tmpUnsigned.delete();
        }
    }
}
