package cn.zzydd.ricktechnology.addon.citadel.map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.List;

/** V1.0.2 的返程木桶预设点。仅描述蓝图，实际放置前仍须核对已加载区块中的占用和支撑。 */
public final class ReturnSites {
    private ReturnSites() {}

    /** facing 从桶指向玩家，墙牌位于桶上方，背靠反方向的墙。 */
    public record Site(int dome, BlockPos barrel, Direction facing) {
        public BlockPos approach() {
            return barrel.relative(facing);
        }
    }

    // 按 CitadelMap.district 分组。ReturnLedger 以桶坐标识别存档中的位置，调整坐标时须兼顾旧记录。
    private static final List<Site> SITES = List.of(
        // 中央穹顶 · 议会裙楼北侧屋顶、塔内高层、三处二层、西侧高台与外圈楼后。
        site(0, -7, 212, -10, Direction.NORTH),
        site(0, 8, 254, 8, Direction.WEST),
        site(0, -74, 206, -68, Direction.SOUTH),
        site(0, 76, 206, -52, Direction.EAST),
        site(0, 38, 206, -7, Direction.WEST),
        site(0, -26, 202, -1, Direction.EAST),
        site(0, -85, 199, 37, Direction.SOUTH),
        site(0, -37, 199, 97, Direction.SOUTH),
        site(0, 97, 199, 35, Direction.EAST),
        site(0, -27, 199, -100, Direction.WEST),

        // 商业穹顶 · 西北、东北、西、东、东南五座楼，各取首层和二层不同位置。
        site(1, 114, 199, -340, Direction.NORTH),
        site(1, 122, 206, -357, Direction.SOUTH),
        site(1, 161, 199, -359, Direction.EAST),
        site(1, 177, 206, -340, Direction.NORTH),
        site(1, 110, 206, -314, Direction.SOUTH),
        site(1, 117, 199, -302, Direction.NORTH),
        site(1, 180, 206, -313, Direction.WEST),
        site(1, 167, 199, -302, Direction.NORTH),
        site(1, 159, 206, -282, Direction.SOUTH),
        site(1, 170, 199, -268, Direction.SOUTH),

        // 莫蒂穹顶 · 南排楼后、北侧两座楼内外、西楼角落与楼上。
        site(2, -337, 199, -5, Direction.SOUTH),
        site(2, -318, 199, -5, Direction.SOUTH),
        site(2, -275, 199, -5, Direction.SOUTH),
        site(2, -316, 199, -75, Direction.NORTH),
        site(2, -308, 199, -91, Direction.NORTH),
        site(2, -279, 206, -74, Direction.EAST),
        site(2, -267, 199, -92, Direction.NORTH),
        site(2, -328, 206, -56, Direction.SOUTH),
        site(2, -315, 199, -56, Direction.WEST),
        site(2, -326, 206, -36, Direction.NORTH),

        // 工业穹顶 · 四座塔背面或侧面、东楼上下层及背街。
        site(3, 172, 199, 248, Direction.WEST),
        site(3, 177, 199, 259, Direction.SOUTH),
        site(3, 241, 199, 211, Direction.EAST),
        site(3, 193, 199, 297, Direction.SOUTH),
        site(3, 231, 199, 297, Direction.SOUTH),
        site(3, 241, 199, 287, Direction.EAST),
        site(3, 250, 199, 244, Direction.EAST),
        site(3, 250, 206, 260, Direction.EAST),
        site(3, 264, 199, 248, Direction.EAST),
        site(3, 264, 199, 260, Direction.EAST)
    );

    private static Site site(int dome, int x, int y, int z, Direction facing) {
        return new Site(dome, new BlockPos(x, y, z), facing);
    }

    public static List<Site> all() {
        return SITES;
    }
}
