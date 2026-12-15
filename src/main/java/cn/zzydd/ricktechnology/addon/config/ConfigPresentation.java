/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfigFile.java}、{@code config/ConfigValues.java}
 * {@code config/EmergencyAftermathOptions.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.config;

import java.util.*;
import java.util.regex.Pattern;

/** User-requested comment/group updates. Assignment text and custom notes stay verbatim. */
final class ConfigPresentation {
    private static final Pattern ASSIGNMENT=Pattern.compile("^\\s*(?:\"([A-Za-z][A-Za-z0-9_]*)\"|'([A-Za-z][A-Za-z0-9_]*)'|([A-Za-z][A-Za-z0-9_]*))\\s*=");
    private static final Map<String,String> SECTIONS=sections();
    private static Map<String,String> sections() {
        Map<String,String> sections=new LinkedHashMap<>(Map.of(
        "ySearchEnabled","#————————Y轴搜索相关——————————",
        "emergencyChunkLoading","#——————————紧急传送相关——————————",
        "pingTeleportSeconds","#——————————标点传送相关——————————",
        "moduleRefillMinIntervalMinutes","#———————无尽传送液升级相关—————————",
        "antiCrushAncientCityChance","#——————————防夹模块相关——————————",
        "voidBaseUsesPerSecond","#——————————虚空升级相关————————————",
        "singleShotDamage","#————————杀伤模块相关————————",
        "parallelMaxRetained","#---------------- 平行宇宙 ----------------"));
        sections.putAll(MultiverseOptions.sections());
        sections.put("citadelRickCapPerDome","#---------------- 瑞城 ----------------");
        sections.put("primeTntDamagesTerrain","#---------------- 蓝枪邀请彩蛋 ----------------");
        sections.put("parallelDecayChance","#---------------- 平行宇宙：返程衰变 ----------------");
        return Collections.unmodifiableMap(sections);
    }
    private static final Set<String> OLD_SECTIONS=Set.of(
        "#【无尽传送液升级非线性动态补液设置。】","#杀伤模块相关",
        "#——————————紧急传送截止——————————","#————————杀伤模块相关——————————");
    private ConfigPresentation(){}
    static String update(String text,Map<String,String> templates){
        String newline=text.contains("\r\n")?"\r\n":"\n";
        List<String> lines=new ArrayList<>(Arrays.asList(text.split("\\r?\\n",-1)));
        Collections.replaceAll(lines,"#Y 轴修正向上尝试次数：1~128；非法值默认 15。","#Y 轴修正的额外出口精查次数上限，整数 1~128，默认 15。原坐标和快速排除的封闭层不计。");
        Collections.replaceAll(lines,"#Y 轴修正的最大tick预算：1~200；非法值默认 20。","#Y 轴修正的最大 tick 预算，整数 1~200，默认 20。另有单次 12 毫秒保护，提前截止回退原坐标。");
        Collections.replaceAll(lines,"# 额外允许停止 Y 搜索的方块 ID，用空格分隔，必须放在双引号内。","# 额外允许的出口介质方块 ID，用空格分隔，必须放在双引号内。");
        Collections.replaceAll(lines,"# 此名单只决定是否停止搜索；不会修改本体碰撞、落点与通行规则，白名单中的实心方块仍可能挡门。","# 可额外允许其他流体、火或细雪。方块的真实碰撞仍生效，允许单层雪等不挡人的空间。");
        // Keep the exact former input and any inline comment for the player, but retire its assignment.
        Integer oldPeriod=assignments(lines).get("moduleRefillMinutes");
        if(oldPeriod!=null)lines.set(oldPeriod,"# 已迁移到最短/最长周期，旧项不再生效："+lines.get(oldPeriod));
        for(var entry:templates.entrySet()){
            if(!entry.getKey().startsWith("void"))continue;
            int at=assignments(lines).getOrDefault(entry.getKey(),-1);if(at<0)continue;
            String note=entry.getValue().substring(0,entry.getValue().indexOf('\n'));
            String old=at==0?"":lines.get(at-1).strip();
            // Replace generated prose only; retain arbitrary player notes and the assignment line.
            if(old.equals(note))continue;
            if(old.equals("# 基础秒费最低0.01，最多两位小数。")||old.equals("# 穿墙附加秒费，可为零。"))lines.set(at-1,note);
            else lines.add(at,note);
        }
        Map<String,Integer> positions=assignments(lines);
        int refund=positions.getOrDefault("moduleOverloadRefund",-1),capacity=positions.getOrDefault("moduleOverloadCapacity",-1);
        if(refund>=0&&capacity>=0){
            int capacityStart=commentsStart(lines,capacity),refundStart=commentsStart(lines,refund);
            boolean alreadyAbove=refund<capacityStart&&lines.subList(refund+1,capacityStart).stream().allMatch(String::isBlank);
            if(!alreadyAbove){
                List<String> block=new ArrayList<>(lines.subList(refundStart,refund+1));
                lines.subList(refundStart,refund+1).clear();
                if(refundStart<capacityStart)capacityStart-=block.size();
                block.add("");lines.addAll(capacityStart,block);
            }
        }
        // The upgrade increment belongs next to the existing overload capacity, including old files.
        positions=assignments(lines);
        int increment=positions.getOrDefault("moduleOverloadCapacityPerLevel",-1);
        capacity=positions.getOrDefault("moduleOverloadCapacity",-1);
        if(increment>=0&&capacity>=0){
            int start=commentsStart(lines,increment);
            if(start!=capacity+1 && !(start>capacity&&lines.subList(capacity+1,start).stream().allMatch(String::isBlank))){
                List<String> block=new ArrayList<>(lines.subList(start,increment+1));
                lines.subList(start,increment+1).clear();
                if(start<capacity)capacity-=block.size();
                block.add(0,"");lines.addAll(capacity+1,block);
            }
        }
        replaceGenerated(lines,"antiCrushAncientCityChance",
            "# 允许 0~50（可小数）；默认/非法值 0.2，表示 0.2%。0 禁止新增，不移除已有物品。",
            "# 允许 0~50（可小数）；默认/非法值 1，表示 1%。0 禁止新增，不移除已有物品。");
        replaceGenerated(lines,"moduleOverloadCapacity",
            "# 无尽传送液模块的超载容量：整数 1~10000；默认/非法值 10，以服务器为准。",
            "# 附魔无尽传送液模块的基础超载容量：整数 1~10000；默认/非法值 10，以服务器为准。");
        replaceGenerated(lines,"moduleOverloadCapacity",
            "# 仅对应模块的绿/黄门枪可用；卸下无尽模块立即清空超载，不影响本体已有传送液。",
            "# 仅安装了传送液超载附魔模块的对应绿/黄门枪可用；卸下模块或移除附魔立即清空超载。");
        replaceGenerated(lines,"moduleRefillMax",
            "# 独立等概率随机，无保底；下限>上限时两项回退 0、2，相等时固定补充。改周期重新计时。",
            "# 独立等概率随机，无保底；下限>上限时两项回退 0、2，相等时固定补充。数量修改从下一轮生效。");
        replaceGenerated(lines,"moduleRefillMinIntervalMinutes",
            "# 拆下模块清除进度；只在原生背包/快捷栏/副手计时，不扫描箱子或模组背包。",
            "# 可在多个升级槽各装一个对应无尽模块；N个模块使同一倒计时按N倍速度推进，周期公式与每次随机补液量不变。\n# 增减模块保留进度，拆下最后一个才清除；只在原生背包/快捷栏/副手计时，不扫描箱子或模组背包。");
        replaceGenerated(lines,"laserMaxStage",
            "# 激光最大增压层数：整数0～100，默认6；0关闭增压，每层伤害/斩杀参数加0.01，最高1；超过6层保留最高光束颜色。连续20tick无有效命中降一层并清零头。",
            "# 激光最大增压层数：整数0～100，默认6；0关闭增压，每层伤害/斩杀参数加0.01，最高1；超过6层保留最高光束颜色。\n# 松开射击后仍每连续20tick无有效命中降一整层并保留零头，不足一层时再等20tick清零；切换模式/关闭杀伤模块立即清零。");
        replaceGenerated(lines,"laserDamage",
            "# 激光伤害比例：0.01～单发减0.10，默认0.20；上限最低0.01。",
            templateNote(templates,"laserDamage"));
        replaceGenerated(lines,"laserFluidMultiplier",
            "# 激光基础耗液倍率：0.1～100，默认1.10。",
            templateNote(templates,"laserFluidMultiplier"));
        replaceGenerated(lines,"laserFluidMultiplier",
            "# 激光耗液倍率：0.1～100，默认1.10；每tick费用=单发耗液/单发间隔tick×本倍率×(0.85+0.03×当前层数)，空射同样收费。",
            templateNote(templates,"laserFluidMultiplier"));
        replaceGenerated(lines,"laserHitsPerStage",
            "# 激光每层所需有效命中tick数：整数1～1200，默认20；同tick命中两个目标只计一次。",
            templateNote(templates,"laserHitsPerStage"));
        replaceGenerated(lines,"parallelOrdinaryRetention",
            "# 普通／基地容器：出现率与数量各保留此比例，0～1；每ID上限10。",
            templateNote(templates,"parallelOrdinaryRetention"));
        replaceGenerated(lines,"parallelOrdinaryRetention",
            "# 普通／基地容器：出现率与数量各保留此比例，0～1；每ID上限10；附属专有遗迹的箱内生成豁免。",
            templateNote(templates,"parallelOrdinaryRetention"));
        replaceGenerated(lines,"parallelGcGraceMinutes",
            "# 无引用宇宙自动回收宽限：服务器运行分钟，正整数。",
            templateNote(templates,"parallelGcGraceMinutes"));
        replaceGenerated(lines,"parallelBaseRetention",
            "# 旧合法值保留：例如0.20现在表示100%出现×20%数量；新建默认30%。","");
        replaceGenerated(lines,"parallelGreenGunChance",
            "# 合格容器首次结算独立绿枪概率，0～1。",
            templateNote(templates,"parallelGreenGunChance"));
        for(String key:MultiverseOptions.templates().keySet())
            replaceGenerated(lines,key,MultiverseOptions.legacyNote(key),templateNote(templates,key));
        return grouped(lines,templates,newline);
    }
    private static String templateNote(Map<String,String> templates,String key){
        String template=templates.get(key);return template.substring(0,template.indexOf('\n'));
    }
    private static void replaceGenerated(List<String> lines,String key,String old,String replacement){
        int at=assignments(lines).getOrDefault(key,-1);if(at<0)return;
        for(int i=commentsStart(lines,at);i<at;i++)if(lines.get(i).strip().equals(old)){
            lines.remove(i);
            if(!replacement.isEmpty())lines.addAll(i,List.of(replacement.split("\n")));
            return;
        }
    }
    /** Move whole option blocks: multiline arrays/strings and inline notes keep their exact text. */
    private static String grouped(List<String> lines,Map<String,String> templates,String newline){
        Set<Integer> comments=new HashSet<>();scan(lines,comments);
        for(int row=lines.size()-1;row>=0;row--)if(comments.contains(row)){
            String note=lines.get(row).strip();
            if(SECTIONS.containsValue(note)||OLD_SECTIONS.contains(note))lines.remove(row);
        }
        List<Map.Entry<String,Integer>> positions=new ArrayList<>(assignments(lines).entrySet());
        positions.sort(Map.Entry.comparingByValue());
        if(positions.isEmpty())return String.join(newline,lines);
        int first=commentsStart(lines,positions.get(0).getValue());
        List<String> output=new ArrayList<>(lines.subList(0,first));
        Map<String,List<String>> blocks=new LinkedHashMap<>();
        for(int i=0;i<positions.size();i++){
            var entry=positions.get(i);
            int start=commentsStart(lines,entry.getValue());
            int end=i+1<positions.size()?commentsStart(lines,positions.get(i+1).getValue()):lines.size();
            List<String> block=new ArrayList<>(lines.subList(start,end));
            while(!block.isEmpty()&&block.get(block.size()-1).isBlank())block.remove(block.size()-1);
            blocks.put(entry.getKey(),block);
        }
        // Unknown user options stay together and retain their original relative order.
        for(var block:blocks.entrySet())if(!templates.containsKey(block.getKey())){
            if(MultiverseOptions.internal(block.getKey()))continue;
            output.addAll(block.getValue());output.add("");
        }
        for(String key:templates.keySet()){
            List<String> block=blocks.get(key);if(block==null)continue;
            String heading=SECTIONS.get(key);if(heading!=null)output.add(heading);
            output.addAll(block);output.add("");
        }
        return String.join(newline,output);
    }
    private static int commentsStart(List<String> lines,int key){
        while(key>0&&lines.get(key-1).stripLeading().startsWith("#"))key--;return key;
    }
    static String scalarToken(String source,String key){
        List<String> lines=Arrays.asList(source.split("\\r?\\n",-1));
        Integer row=assignments(lines).get(key);if(row==null)return "";
        String line=lines.get(row);return line.substring(line.indexOf('=')+1).split("#",2)[0].strip();
    }
    /** Minimal lexical scan: quoted multiline content must never masquerade as a root key. */
    private static Map<String,Integer> assignments(List<String> lines){
        return scan(lines,null);
    }
    private static Map<String,Integer> scan(List<String> lines,Set<Integer> rootComments){
        Map<String,Integer> result=new LinkedHashMap<>();String multiline=null;int depth=0;
        for(int row=0;row<lines.size();row++){
            String line=lines.get(row);
            if(multiline==null&&depth==0){
                if(rootComments!=null&&line.stripLeading().startsWith("#"))rootComments.add(row);
                var matcher=ASSIGNMENT.matcher(line);
                if(matcher.find())for(int group=1;group<=3;group++)if(matcher.group(group)!=null)result.putIfAbsent(matcher.group(group),row);
            }
            char quote=0;
            for(int i=0;i<line.length();i++){
                if(multiline!=null){
                    if(multiline.equals("\"\"\"")&&line.charAt(i)=='\\'){i++;continue;}
                    if(line.startsWith(multiline,i)){i+=2;multiline=null;}continue;
                }
                char c=line.charAt(i);
                if(quote!=0){if(quote=='"'&&c=='\\')i++;else if(c==quote)quote=0;continue;}
                if(c=='#')break;
                if(line.startsWith("\"\"\"",i)||line.startsWith("'''",i)){multiline=line.substring(i,i+3);i+=2;}
                else if(c=='"'||c=='\'')quote=c;
                else if(c=='['||c=='{')depth++;
                else if(c==']'||c=='}')depth--;
            }
        }
        return result;
    }
}
