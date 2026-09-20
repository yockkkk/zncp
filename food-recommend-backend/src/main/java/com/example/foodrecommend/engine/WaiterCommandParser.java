package com.example.foodrecommend.engine;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.StoreTableMapper;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
public class WaiterCommandParser {

    private final StoreTableMapper storeTableMapper;

    // 意图正则
    private static final Pattern DIRTY_TABLES_PATTERN = Pattern.compile(".*(待清台|待清理|要清台|要清理|清台桌位|待清|需要清台).*");
    private static final Pattern RUSH_ORDER_PATTERN = Pattern.compile(".*(催一下|催单|催下|加急|催菜|催).*");
    private static final Pattern TRANSFER_TABLE_PATTERN = Pattern.compile("(?:把|将)?\\s*([A-Za-z0-9一二两三四五六七八九十]+号?桌?)\\s*(?:换到|换至|转到|转至|换成|转移到)\\s*([A-Za-z0-9一二两三四五六七八九十]+号?桌?)");
    private static final Pattern ABNORMAL_CLEAR_PATTERN = Pattern.compile(".*(?:审批|批准|同意)?\\s*([A-Za-z0-9一二两三四五六七八九十]+号?桌?)\\s*(?:的)?\\s*异常清台.*");
    private static final Pattern OCCUPIED_TABLES_PATTERN = Pattern.compile(".*(就餐中|占用桌位|在吃|就餐桌位).*");
    private static final Pattern IDLE_TABLES_PATTERN = Pattern.compile(".*(空闲桌位|空桌|没人的桌).*");
    private static final Pattern CLEAN_TABLE_PATTERN = Pattern.compile(".*(?:完成清台|已清台|清扫完成|清台完成|清理完|清理|打扫).*");
    private static final Pattern TABLE_DETAIL_PATTERN = Pattern.compile(".*(?:状态|情况|有人吗|坐人了吗|信息).*");
    private static final Pattern ORDERS_QUERY_PATTERN = Pattern.compile(".*(未完成订单|待制作|待出餐|待备菜|未上菜品|所有订单|查看订单|待接单).*");
    private static final Pattern PERFORMANCE_QUERY_PATTERN = Pattern.compile(".*(我的业绩|出餐业绩|服务业绩|送了多少单|提成|绩效).*");
    private static final Pattern OUT_OF_SCOPE_PATTERN = Pattern.compile(".*(修改.*价|改价|删除菜品|下架菜品|利润报表|店主设置|天气|股票|机票|电影|火车票|游戏).*");

    // 菜品状态流转正则: "3号桌的小炒肉已上桌", "A01的剁椒鱼头已出餐", "2号桌牛肉制作中"
    private static final Pattern DISH_STATUS_PATTERN = Pattern.compile(
            "(?:给|将|把)?\\s*([A-Za-z0-9一二两三四五六七八九十]+号?桌?)\\s*(?:的)?\\s*(.+?)\\s*(已上桌|上桌|已上齐|上齐|完成上菜|已传菜|已出餐|出餐完成|出餐了|做好了|已做好|待传菜|制作中|正在做|开始制作|开做|烹饪中|在炒|在做)$");

    // 退菜退单正则: "5号桌退菜红烧肉", "退菜5号桌红烧肉", "5号桌红烧肉退菜"
    private static final Pattern DISH_RETURN_PATTERN_1 = Pattern.compile(
            "(?:给|帮)?\\s*([A-Za-z0-9一二两三四五六七八九十]+号?桌?)\\s*(?:的)?\\s*(?:退菜|退单)\\s*(?:一份|1份)?\\s*(.+)");
    private static final Pattern DISH_RETURN_PATTERN_2 = Pattern.compile(
            "(?:给|帮)?\\s*(?:退菜|退单)\\s*([A-Za-z0-9一二两三四五六七八九十]+号?桌?)\\s*(?:的)?\\s*(?:一份|1份)?\\s*(.+)");
    private static final Pattern DISH_RETURN_PATTERN_3 = Pattern.compile(
            "(?:给|帮)?\\s*([A-Za-z0-9一二两三四五六七八九十]+号?桌?)\\s*(?:的)?\\s*(.+?)\\s*(?:退菜|退单)$");

    // 桌号提取正则
    private static final Pattern TABLE_EXTRACT_PATTERN = Pattern.compile("([A-Za-z]?\\d{1,3}|[一二两三四五六七八九十]+)号?桌|([a-zA-Z]\\d{1,3})");

    public WaiterCommandParser(StoreTableMapper storeTableMapper) {
        this.storeTableMapper = storeTableMapper;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParsedCommand {
        private String intent;
        private String rawText;
        private Long tableId;
        private String tableNumber;
        private Long fromTableId;
        private String fromTableNumber;
        private Long toTableId;
        private String toTableNumber;
        private Integer targetStatus;
        private String reason;
        private String clarifyPrompt;
        private String dishName;
        private String targetDishStatus;
    }

    public ParsedCommand parse(Long storeId, String text) {
        if (text == null || text.trim().isEmpty()) {
            return ParsedCommand.builder().intent("UNKNOWN").rawText(text).build();
        }
        String clean = text.trim();

        // 0. 越权管理与非餐饮业务越界拦截
        if (OUT_OF_SCOPE_PATTERN.matcher(clean).matches()) {
            return ParsedCommand.builder()
                    .intent("OUT_OF_SCOPE_FALLBACK")
                    .rawText(clean)
                    .build();
        }

        // 0.5 菜品状态流转与退菜指令检测 (Feature 10: "3号桌的小炒肉已上桌", "A01的剁椒鱼头已出餐", "2号桌牛肉制作中", "5号桌退菜红烧肉")
        Matcher retMatcher1 = DISH_RETURN_PATTERN_1.matcher(clean);
        Matcher retMatcher2 = DISH_RETURN_PATTERN_2.matcher(clean);
        Matcher retMatcher3 = DISH_RETURN_PATTERN_3.matcher(clean);
        String returnTableRaw = null;
        String returnDishRaw = null;
        if (retMatcher1.matches()) {
            returnTableRaw = retMatcher1.group(1);
            returnDishRaw = retMatcher1.group(2);
        } else if (retMatcher2.matches()) {
            returnTableRaw = retMatcher2.group(1);
            returnDishRaw = retMatcher2.group(2);
        } else if (retMatcher3.matches()) {
            returnTableRaw = retMatcher3.group(1);
            returnDishRaw = retMatcher3.group(2);
        }

        if (returnTableRaw != null && returnDishRaw != null) {
            String cleanDish = returnDishRaw.replaceAll("^(一份|1份|的)", "").trim();
            if (!cleanDish.isEmpty()) {
                StoreTable table = resolveTable(storeId, returnTableRaw);
                return ParsedCommand.builder()
                        .intent("DISH_STATUS_UPDATE")
                        .rawText(clean)
                        .tableId(table != null ? table.getId() : null)
                        .tableNumber(table != null ? table.getTableNumber() : returnTableRaw)
                        .dishName(cleanDish)
                        .targetDishStatus("RETURNED")
                        .build();
            }
        }

        Matcher dishMatcher = DISH_STATUS_PATTERN.matcher(clean);
        if (dishMatcher.matches()) {
            String tableRaw = dishMatcher.group(1);
            String rawDish = dishMatcher.group(2);
            String actionRaw = dishMatcher.group(3);

            String cleanDish = rawDish.replaceAll("^(一份|1份|的)", "").trim();
            if (!cleanDish.isEmpty()) {
                String targetStatus = "COOKING";
                if (actionRaw.matches("已上桌|上桌|已上齐|上齐|完成上菜|已传菜")) {
                    targetStatus = "SERVED";
                } else if (actionRaw.matches("已出餐|出餐完成|出餐了|做好了|已做好|待传菜")) {
                    targetStatus = "READY";
                } else if (actionRaw.matches("制作中|正在做|开始制作|开做|烹饪中|在炒|在做")) {
                    targetStatus = "COOKING";
                }

                StoreTable table = resolveTable(storeId, tableRaw);
                return ParsedCommand.builder()
                        .intent("DISH_STATUS_UPDATE")
                        .rawText(clean)
                        .tableId(table != null ? table.getId() : null)
                        .tableNumber(table != null ? table.getTableNumber() : tableRaw)
                        .dishName(cleanDish)
                        .targetDishStatus(targetStatus)
                        .build();
            }
        }

        if (clean.equals("退菜") || clean.equals("退单")) {
            return ParsedCommand.builder()
                    .intent("CLARIFICATION_NEEDED")
                    .rawText(clean)
                    .clarifyPrompt("未能识别退菜的桌号与菜品，请说明如：'5号桌退菜红烧肉'。")
                    .build();
        }

        // 1. 换桌指令检测: "把2号桌换到5号桌", "A02换到A05"
        Matcher transferMatcher = TRANSFER_TABLE_PATTERN.matcher(clean);
        if (transferMatcher.find()) {
            String fromRaw = transferMatcher.group(1);
            String toRaw = transferMatcher.group(2);
            StoreTable fromTable = resolveTable(storeId, fromRaw);
            StoreTable toTable = resolveTable(storeId, toRaw);
            return ParsedCommand.builder()
                    .intent("TABLE_TRANSFER")
                    .rawText(clean)
                    .fromTableId(fromTable != null ? fromTable.getId() : null)
                    .fromTableNumber(fromTable != null ? fromTable.getTableNumber() : fromRaw)
                    .toTableId(toTable != null ? toTable.getId() : null)
                    .toTableNumber(toTable != null ? toTable.getTableNumber() : toRaw)
                    .build();
        } else if (clean.contains("换桌") || clean.contains("转桌")) {
            return ParsedCommand.builder()
                    .intent("CLARIFICATION_NEEDED")
                    .rawText(clean)
                    .clarifyPrompt("未能识别完整的换桌桌号，请说明如：'把2号桌换到5号桌'。")
                    .build();
        }

        // 2. 审批异常清台: "审批A02异常清台", "A02异常清台"
        Matcher abnMatcher = ABNORMAL_CLEAR_PATTERN.matcher(clean);
        if (abnMatcher.find()) {
            String tableRaw = abnMatcher.group(1);
            StoreTable table = resolveTable(storeId, tableRaw);
            return ParsedCommand.builder()
                    .intent("ABNORMAL_CLEAR")
                    .rawText(clean)
                    .tableId(table != null ? table.getId() : null)
                    .tableNumber(table != null ? table.getTableNumber() : tableRaw)
                    .build();
        } else if (clean.contains("异常清台")) {
            return ParsedCommand.builder()
                    .intent("CLARIFICATION_NEEDED")
                    .rawText(clean)
                    .clarifyPrompt("未能识别需要审批异常清台的桌号，请说明如：'审批A02异常清台'。")
                    .build();
        }

        // 3. 待清台过滤: "查看所有待清台桌位", "待清台桌位"
        if (DIRTY_TABLES_PATTERN.matcher(clean).matches()) {
            return ParsedCommand.builder()
                    .intent("FILTER_DIRTY_TABLES")
                    .rawText(clean)
                    .targetStatus(2)
                    .build();
        }

        // 4. 正常清洁完成清台: "A01完成清台", "清理3号桌", "打扫2号桌"
        if (CLEAN_TABLE_PATTERN.matcher(clean).matches()) {
            String tableRaw = extractFirstTableNumber(clean);
            if (tableRaw != null) {
                StoreTable table = resolveTable(storeId, tableRaw);
                return ParsedCommand.builder()
                        .intent("CLEAN_TABLE")
                        .rawText(clean)
                        .tableId(table != null ? table.getId() : null)
                        .tableNumber(table != null ? table.getTableNumber() : tableRaw)
                        .build();
            } else if (clean.equals("清台") || clean.equals("清理")) {
                return ParsedCommand.builder()
                        .intent("CLARIFICATION_NEEDED")
                        .rawText(clean)
                        .clarifyPrompt("请说明您需要清台的具体桌号，例如：'A01完成清台' 或 '清理3号桌'。")
                        .build();
            }
        }

        // 5. 催单指令: "催一下3号桌所有未上菜品", "给A03催单"
        if (RUSH_ORDER_PATTERN.matcher(clean).matches()) {
            String tableRaw = extractFirstTableNumber(clean);
            if (tableRaw != null) {
                StoreTable table = resolveTable(storeId, tableRaw);
                return ParsedCommand.builder()
                        .intent("RUSH_TABLE_ORDERS")
                        .rawText(clean)
                        .tableId(table != null ? table.getId() : null)
                        .tableNumber(table != null ? table.getTableNumber() : tableRaw)
                        .build();
            } else {
                return ParsedCommand.builder()
                        .intent("CLARIFICATION_NEEDED")
                        .rawText(clean)
                        .clarifyPrompt("未能识别您要催单的具体桌号，请说明如：'催一下3号桌所有未上菜品'。")
                        .build();
            }
        }

        // 6. 查看单桌详情洞察: "查看A01状态", "3号桌情况", "A02有人吗"
        if (TABLE_DETAIL_PATTERN.matcher(clean).matches()) {
            String tableRaw = extractFirstTableNumber(clean);
            if (tableRaw != null) {
                StoreTable table = resolveTable(storeId, tableRaw);
                return ParsedCommand.builder()
                        .intent("QUERY_TABLE_DETAIL")
                        .rawText(clean)
                        .tableId(table != null ? table.getId() : null)
                        .tableNumber(table != null ? table.getTableNumber() : tableRaw)
                        .build();
            }
        }

        // 7. 查看待出餐/未完成订单: "查看所有待出餐订单", "待制作订单"
        if (ORDERS_QUERY_PATTERN.matcher(clean).matches()) {
            return ParsedCommand.builder()
                    .intent("QUERY_ORDERS")
                    .rawText(clean)
                    .build();
        }

        // 8. 查看服务员业绩与任务: "查看我的出餐业绩", "今天送了多少单"
        if (PERFORMANCE_QUERY_PATTERN.matcher(clean).matches()) {
            return ParsedCommand.builder()
                    .intent("QUERY_PERFORMANCE")
                    .rawText(clean)
                    .build();
        }

        // 9. 查看就餐中桌位
        if (OCCUPIED_TABLES_PATTERN.matcher(clean).matches()) {
            return ParsedCommand.builder()
                    .intent("QUERY_TABLES")
                    .targetStatus(1)
                    .rawText(clean)
                    .build();
        }

        // 10. 查看空闲桌位
        if (IDLE_TABLES_PATTERN.matcher(clean).matches()) {
            return ParsedCommand.builder()
                    .intent("QUERY_TABLES")
                    .targetStatus(0)
                    .rawText(clean)
                    .build();
        }

        return ParsedCommand.builder()
                .intent("UNKNOWN")
                .rawText(clean)
                .build();
    }

    /** 提取文本中出现的第一个桌号字符串 */
    private String extractFirstTableNumber(String text) {
        Matcher matcher = TABLE_EXTRACT_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group(0);
        }
        return null;
    }

    /** 智能多模式桌位解析：支持 "3", "3号桌", "A03", "A3", "三号桌" 等与数据库 store_table 对齐 */
    public StoreTable resolveTable(Long storeId, String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        Long targetStoreId = storeId != null ? storeId : 1L;
        String s = raw.trim().replaceAll("[号桌]", "");

        // 中文数字转换
        s = s.replace("一", "1").replace("二", "2").replace("两", "2")
             .replace("三", "3").replace("四", "4").replace("五", "5")
             .replace("六", "6").replace("七", "7").replace("八", "8")
             .replace("九", "9").replace("十", "10");

        List<StoreTable> tables = storeTableMapper.selectList(
                new LambdaQueryWrapper<StoreTable>().eq(StoreTable::getStoreId, targetStoreId));
        if (tables == null || tables.isEmpty()) {
            return null;
        }

        // 1. 完全精确匹配 tableNumber (大小写不敏感)
        for (StoreTable t : tables) {
            if (t.getTableNumber().equalsIgnoreCase(s)) {
                return t;
            }
        }

        // 2. 补前缀 A0 匹配：如 "3" -> "A03"
        String paddedA = "A0" + s;
        for (StoreTable t : tables) {
            if (t.getTableNumber().equalsIgnoreCase(paddedA)) {
                return t;
            }
        }

        // 3. 匹配 ID
        try {
            Long id = Long.parseLong(s);
            for (StoreTable t : tables) {
                if (t.getId().equals(id)) {
                    return t;
                }
            }
        } catch (NumberFormatException ignored) {}

        // 4. 包含匹配 (例如 A03 包含 3)
        for (StoreTable t : tables) {
            if (t.getTableNumber().toLowerCase().endsWith(s.toLowerCase())) {
                return t;
            }
        }

        return null;
    }
}
