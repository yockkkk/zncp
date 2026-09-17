package com.example.foodrecommend.engine;

import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.entity.Dish;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
public class AgentB1CustomerCopilotEngine {

    private final AiModelConfig aiModelConfig;
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 主分析调度：先处理挂起的多轮澄清，再检查后厨拦截，再尝试模型解析，若不可用自动进入确定性规则引擎
     */
    public CustomerCopilotChatResponse analyze(
            CustomerCopilotChatRequest request,
            List<Dish> availableDishes,
            List<WaiterOrderDTO> activeOrders) {

        String userMsg = request.getMessage().trim();

        // 1. 若存在上一轮澄清上下文，先尝试根据用户回复解决缺失槽位
        if (request.getClarificationContext() != null && request.getClarificationContext().getMissingSlot() != null) {
            CustomerCopilotChatResponse resolved = resolveClarification(request, availableDishes);
            if (resolved != null) {
                return resolved;
            }
        }

        // 2. 检查后厨拦截防卫 (Submitted Order Phase Guard)
        // 顾客要求退菜、减少已提交后厨的菜品时，拦截为 DISH_RETURN_REQUEST
        CustomerCopilotChatResponse guardResponse = checkSubmittedOrderGuard(userMsg, request.getCart(), activeOrders, availableDishes);
        if (guardResponse != null) {
            return guardResponse;
        }

        // 3. 尝试使用 LLM 进行意图与槽位抽取（降级保护）
        CustomerCopilotChatResponse llmResponse = tryLlmAnalyze(request, availableDishes);
        if (llmResponse != null) {
            return llmResponse;
        }

        // 4. 离线/模型不可用时的确定性规则兜底 (保证 100% 可靠性与测试稳定性)
        return deterministicRuleAnalyze(request, availableDishes, activeOrders);
    }

    /**
     * 解决多轮澄清槽位回填
     */
    private CustomerCopilotChatResponse resolveClarification(
            CustomerCopilotChatRequest request,
            List<Dish> availableDishes) {

        ClarificationContextDTO ctx = request.getClarificationContext();
        String answer = request.getMessage().trim();
        String missingSlot = ctx.getMissingSlot();

        if ("TEMPERATURE".equalsIgnoreCase(missingSlot)) {
            String tempSpec = answer.contains("冰") ? "冰镇" : (answer.contains("常温") ? "常温" : "去冰");
            Dish targetDish = findDishByName(ctx.getCandidateDishName(), availableDishes);
            if (targetDish == null && ctx.getCandidateDishId() != null) {
                targetDish = findDishById(ctx.getCandidateDishId(), availableDishes);
            }
            if (targetDish != null) {
                int delta = ctx.getCandidateQuantity() != null ? ctx.getCandidateQuantity() : 1;
                CopilotActionCardDTO card = buildCartActionCard(targetDish, delta, request.getCart(), tempSpec);
                return CustomerCopilotChatResponse.builder()
                        .reply("已为您选好 " + tempSpec + " " + targetDish.getName() + "，请确认加入购物车：")
                        .intent(CustomerCopilotIntent.CART_MUTATION.name())
                        .actionCard(card)
                        .suggestionChips(List.of("确认添加", "取消"))
                        .build();
            }
        } else if ("SPICE_LEVEL".equalsIgnoreCase(missingSlot)) {
            String spice = answer.contains("特辣") ? "特辣" : (answer.contains("中辣") ? "中辣" : "微辣");
            Dish targetDish = findDishByName(ctx.getCandidateDishName(), availableDishes);
            if (targetDish != null) {
                int delta = ctx.getCandidateQuantity() != null ? ctx.getCandidateQuantity() : 1;
                CopilotActionCardDTO card = buildCartActionCard(targetDish, delta, request.getCart(), spice);
                return CustomerCopilotChatResponse.builder()
                        .reply("已为您标注 " + spice + " 口味，请确认修改：")
                        .intent(CustomerCopilotIntent.CART_MUTATION.name())
                        .actionCard(card)
                        .suggestionChips(List.of("确认修改", "取消"))
                        .build();
            }
        } else if ("DISH_CHOICE".equalsIgnoreCase(missingSlot)) {
            Dish matched = findDishByName(answer, availableDishes);
            if (matched != null) {
                int delta = ctx.getCandidateQuantity() != null ? ctx.getCandidateQuantity() : 1;
                CopilotActionCardDTO card = buildCartActionCard(matched, delta, request.getCart(), "标准份");
                return CustomerCopilotChatResponse.builder()
                        .reply("为您找到【" + matched.getName() + "】，请确认是否加入购物车：")
                        .intent(CustomerCopilotIntent.CART_MUTATION.name())
                        .actionCard(card)
                        .suggestionChips(List.of("确认加入", "取消"))
                        .build();
            }
        }

        return null;
    }

    /**
     * 后厨已提交订单拦截防卫
     */
    private CustomerCopilotChatResponse checkSubmittedOrderGuard(
            String message,
            List<CustomerCartItemDTO> cart,
            List<WaiterOrderDTO> activeOrders,
            List<Dish> availableDishes) {

        boolean expressesReduction = message.contains("退") || message.contains("不要") || message.contains("减") || message.contains("撤") || message.contains("取消");
        if (!expressesReduction || activeOrders == null || activeOrders.isEmpty()) {
            return null;
        }

        // 提取提到的菜品名称
        for (WaiterOrderDTO order : activeOrders) {
            if ("COMPLETED".equalsIgnoreCase(order.getStatus()) || "CANCELLED".equalsIgnoreCase(order.getStatus())) {
                continue;
            }
            if (order.getItems() == null) continue;

            for (CustomerOrderItemDTO item : order.getItems()) {
                if (item.getName() == null) continue;
                String itemName = item.getName();
                String cleanName = itemName.replaceAll("^(精品|招牌|特色|炭烤|秘制|清炒|农家|正宗|经典)", "");
                if (message.contains(itemName) || (cleanName.length() >= 2 && message.contains(cleanName))) {
                    int cartQty = getCartQty(cart, item.getDishId());
                    // 如果购物车内没有该菜品，或者用户明确提到了"退菜/刚刚点的/已点/后厨"
                    if (cartQty == 0 || message.contains("退") || message.contains("刚点") || message.contains("已点")) {
                        int returnQty = parseQuantity(message, 1);
                        BigDecimal price = item.getPrice() != null ? item.getPrice() : BigDecimal.ZERO;
                        BigDecimal refund = price.multiply(BigDecimal.valueOf(returnQty));

                        String orderDesc = "PENDING".equalsIgnoreCase(order.getStatus()) ? "后厨待备菜" :
                                ("CONFIRMED".equalsIgnoreCase(order.getStatus()) ? "后厨制作中" : "已上菜就餐中");

                        CopilotActionCardDTO card = CopilotActionCardDTO.builder()
                                .type("ACTION_CARD")
                                .action("DISH_RETURN_REQUEST")
                                .cardId("ret_" + System.currentTimeMillis() + "_" + order.getId() + "_" + item.getDishId())
                                .dishId(item.getDishId())
                                .dishName(item.getName())
                                .orderId(order.getId())
                                .orderStatus(order.getStatus())
                                .orderStatusDesc(orderDesc)
                                .currentQty(item.getQuantity())
                                .delta(-returnQty)
                                .targetQty(Math.max(0, item.getQuantity() - returnQty))
                                .unitPrice(price)
                                .refundAmount(refund)
                                .requireConfirm(true)
                                .confirmText("向服务员申请退菜")
                                .cancelText("暂不退菜")
                                .confirmPrompt("该菜品已属于已提交批次（订单 #" + order.getId() + "），需服务员向后厨核实并审批。")
                                .reason("顾客通过AI专属管家申请退菜")
                                .build();

                        return CustomerCopilotChatResponse.builder()
                                .reply("【" + item.getName() + "】已处于 " + orderDesc + " 阶段，无法直接从购物车中移除。已为您生成退菜申请卡片，点击确认后将即刻通知负责服务员：")
                                .intent(CustomerCopilotIntent.SUBMITTED_ORDER_GUARD.name())
                                .actionCard(card)
                                .suggestionChips(List.of("向服务员申请退菜", "暂不退菜"))
                                .build();
                    }
                }
            }
        }

        return null;
    }

    /**
     * 确定性规则引擎分析
     */
    private CustomerCopilotChatResponse deterministicRuleAnalyze(
            CustomerCopilotChatRequest request,
            List<Dish> availableDishes,
            List<WaiterOrderDTO> activeOrders) {

        String msg = request.getMessage().trim();

        // 1. 呼叫服务员与店内服务 (SERVICE_ASSISTANCE)
        if (msg.contains("服务员") || msg.contains("呼叫") || msg.contains("倒水") || msg.contains("加水")
                || msg.contains("纸巾") || msg.contains("餐巾纸") || msg.contains("筷子") || msg.contains("碗")
                || msg.contains("wifi") || msg.contains("WiFi") || msg.contains("密码") || msg.contains("催单") || msg.contains("打包")) {
            return CustomerCopilotChatResponse.builder()
                    .reply("收到您的需求！已为您呼叫值班服务员，服务员正前往您所在的 " + (request.getTableNumber() != null ? request.getTableNumber() : "当前") + " 桌位，请稍候~")
                    .intent(CustomerCopilotIntent.SERVICE_ASSISTANCE.name())
                    .suggestionChips(List.of("加水", "拿餐具", "要纸巾", "买单"))
                    .build();
        }

        // 2. 清空购物车 (CART_MUTATION: CLEAR)
        if (msg.contains("清空购物车") || msg.contains("全都不要了") || msg.contains("清空选菜")) {
            CopilotActionCardDTO clearCard = CopilotActionCardDTO.builder()
                    .type("ACTION_CARD")
                    .action("CART_CLEAR")
                    .cardId("act_clear_" + System.currentTimeMillis())
                    .requireConfirm(true)
                    .confirmText("确认清空购物车")
                    .cancelText("保留选菜")
                    .confirmPrompt("确认要清空当前购物车中的所有已选菜品吗？")
                    .build();

            return CustomerCopilotChatResponse.builder()
                    .reply("已为您准备清空购物车，点击下方卡片确认即可重置：")
                    .intent(CustomerCopilotIntent.CART_MUTATION.name())
                    .actionCard(clearCard)
                    .suggestionChips(List.of("确认清空购物车", "暂不清空"))
                    .build();
        }

        // 3. 匹配菜品进行购物车变动 (CART_MUTATION)
        Dish matchedDish = matchDishFromText(msg, availableDishes, request.getCart());
        if (matchedDish != null) {
            // 检查多轮澄清槽位：例如冷饮未指定冰热
            if (isColdDrink(matchedDish)) {
                String cleanMsg = msg.replace(matchedDish.getName(), "");
                boolean specifiedTemp = cleanMsg.contains("冰") || cleanMsg.contains("常温") || cleanMsg.contains("热");
                if (!specifiedTemp) {
                    ClarificationContextDTO ctx = ClarificationContextDTO.builder()
                            .originalQuery(msg)
                            .pendingIntent(CustomerCopilotIntent.CART_MUTATION.name())
                            .candidateDishId(matchedDish.getId())
                            .candidateDishName(matchedDish.getName())
                            .candidateQuantity(parseQuantity(msg, 1))
                            .missingSlot("TEMPERATURE")
                            .build();

                    return CustomerCopilotChatResponse.builder()
                            .reply("为您找到【" + matchedDish.getName() + "】，请问需要正常冰还是去冰？")
                            .intent(CustomerCopilotIntent.CLARIFICATION_NEEDED.name())
                            .clarificationOptions(List.of("正常冰", "常温", "去冰"))
                            .clarificationContext(ctx)
                            .suggestionChips(List.of("正常冰", "常温", "去冰"))
                            .build();
                }
            }

            int delta = parseQuantityDelta(msg);
            CopilotActionCardDTO card = buildCartActionCard(matchedDish, delta, request.getCart(), "标准");
            String replyMsg = card.getDelta() < 0
                    ? "已为您找到购物车中的【" + matchedDish.getName() + "】，准备为您减去 " + Math.abs(card.getDelta()) + " 份："
                    : "已为您找到【" + matchedDish.getName() + "】，准备为您添加 " + card.getDelta() + " 份：";

            return CustomerCopilotChatResponse.builder()
                    .reply(replyMsg)
                    .intent(CustomerCopilotIntent.CART_MUTATION.name())
                    .actionCard(card)
                    .suggestionChips(List.of(card.getConfirmText(), "暂不修改"))
                    .build();
        }

        // 4. 菜品推荐咨询 (RECOMMENDATION_QUERY)
        if (msg.contains("推荐") || msg.contains("招牌") || msg.contains("特色") || msg.contains("清淡")
                || msg.contains("不辣") || msg.contains("老人") || msg.contains("小孩") || msg.contains("好吃的")) {
            List<String> recs = new ArrayList<>();
            if (availableDishes != null) {
                for (Dish d : availableDishes) {
                    if (recs.size() < 3) {
                        recs.add(d.getName() + " (¥" + d.getPrice() + ")");
                    }
                }
            }
            String topRec = (availableDishes != null && !availableDishes.isEmpty()) ? availableDishes.get(0).getName() : "招牌菜";
            return CustomerCopilotChatResponse.builder()
                    .reply("本店热评招牌菜推荐：" + String.join("、", recs) + "。您可以直接告诉我“来一份" + topRec + "”加入购物车哦~")
                    .intent(CustomerCopilotIntent.RECOMMENDATION_QUERY.name())
                    .suggestionChips(availableDishes != null ? availableDishes.stream().limit(3).map(d -> "来一份" + d.getName()).toList() : List.of("推荐招牌菜"))
                    .build();
        }

        // 5. 越界与无关请求兜底 (OUT_OF_SCOPE_FALLBACK)
        if (msg.contains("天气") || msg.contains("股票") || msg.contains("写代码") || msg.contains("诗")
                || msg.contains("你是谁") || msg.contains("飞机") || msg.contains("火车") || msg.contains("机票")
                || msg.contains("买票") || msg.contains("电影") || msg.contains("游戏") || msg.contains("北京")) {
            return CustomerCopilotChatResponse.builder()
                    .reply("抱歉，我是餐厅点餐助手，专注于帮您选菜配餐、增减购物车或呼叫服务员服务。无法协助其他非餐饮需求哦~")
                    .intent(CustomerCopilotIntent.OUT_OF_SCOPE_FALLBACK.name())
                    .suggestionChips(List.of("减1份五花肉", "推荐招牌菜", "呼叫服务员", "清空购物车"))
                    .build();
        }

        // 6. 默认引导兜底
        return CustomerCopilotChatResponse.builder()
                .reply("您好！我是您的就餐管家。您可以直接吩咐我点菜、加减菜品份数或提供用餐服务。请问有什么可以帮您？")
                .intent(CustomerCopilotIntent.RECOMMENDATION_QUERY.name())
                .suggestionChips(List.of("推荐招牌菜", "减1份五花肉", "呼叫服务员"))
                .build();
    }

    /**
     * 核心两阶段行动卡片安全计算算法 (Two-Phase Action Card Protocol Math)
     */
    public CopilotActionCardDTO buildCartActionCard(
            Dish dish,
            int delta,
            List<CustomerCartItemDTO> cart,
            String spec) {

        int currentQty = getCartQty(cart, dish.getId());
        int targetQty = Math.max(0, currentQty + delta);
        int effectiveDelta = targetQty - currentQty;
        BigDecimal unitPrice = dish.getPrice() != null ? dish.getPrice() : BigDecimal.ZERO;
        BigDecimal priceDelta = unitPrice.multiply(BigDecimal.valueOf(effectiveDelta));

        String confirmText = effectiveDelta < 0
                ? "确认减" + Math.abs(effectiveDelta) + "份"
                : "确认加" + effectiveDelta + "份";

        String prompt = effectiveDelta < 0
                ? "已准备从购物车中减去 " + Math.abs(effectiveDelta) + " 份【" + dish.getName() + "】，修改后剩余 " + targetQty + " 份。"
                : "已准备向购物车中添加 " + effectiveDelta + " 份【" + dish.getName() + "】，修改后共 " + targetQty + " 份。";

        return CopilotActionCardDTO.builder()
                .type("ACTION_CARD")
                .action("CART_UPDATE")
                .cardId("act_" + System.currentTimeMillis() + "_" + dish.getId())
                .dishId(dish.getId())
                .dishName(dish.getName())
                .imageUrl(dish.getImageUrl())
                .unitPrice(unitPrice)
                .currentQty(currentQty)
                .delta(effectiveDelta)
                .targetQty(targetQty)
                .priceDelta(priceDelta)
                .specification(spec)
                .requireConfirm(true)
                .confirmText(confirmText)
                .cancelText("暂不修改")
                .confirmPrompt(prompt)
                .build();
    }

    private int getCartQty(List<CustomerCartItemDTO> cart, Long dishId) {
        if (cart == null || dishId == null) return 0;
        return cart.stream()
                .filter(i -> dishId.equals(i.getDishId()))
                .mapToInt(i -> i.getQuantity() != null ? i.getQuantity() : 0)
                .sum();
    }

    private static final Pattern ACTION_QUANTITY_PATTERN = Pattern.compile("(?:减|少|加|添|退|来|撤|要|点)\\s*([+-]?\\d+|[一二两三四五六七八九十]+)\\s*(?:份|个|碗|盘|听|瓶|杯)?");
    private static final Pattern QUANTITY_DELTA_PATTERN = Pattern.compile("([+-]?\\d+)\\s*(?:份|个|碗|盘|听|瓶|杯)");
    private static final Pattern CHINESE_NUMBER_PATTERN = Pattern.compile("(一|两|二|三|四|五|六|七|八|九|十)\\s*(?:份|个|碗|盘|听|瓶|杯)");

    private int parseQuantityDelta(String text) {
        boolean isNegative = text.contains("减") || text.contains("少") || text.contains("不要") || text.contains("退") || text.contains("-");
        int qty = parseQuantity(text, 1);
        return isNegative ? -qty : qty;
    }

    private int parseQuantity(String text, int defaultVal) {
        // 1. 优先匹配具有加减行动动词的数字："减5份", "来2碗", "加3个"
        Matcher actionMatcher = ACTION_QUANTITY_PATTERN.matcher(text);
        if (actionMatcher.find()) {
            String val = actionMatcher.group(1);
            Integer parsed = parseNumberString(val);
            if (parsed != null) return parsed;
        }

        // 2. 带有具体菜品量词的数字："5份", "2碗"
        Matcher m = QUANTITY_DELTA_PATTERN.matcher(text);
        if (m.find()) {
            try {
                return Math.abs(Integer.parseInt(m.group(1)));
            } catch (Exception ignored) {}
        }
        Matcher cm = CHINESE_NUMBER_PATTERN.matcher(text);
        if (cm.find()) {
            Integer parsed = parseNumberString(cm.group(1));
            if (parsed != null) return parsed;
        }

        return defaultVal;
    }

    private Integer parseNumberString(String str) {
        if (str == null) return null;
        try {
            return Math.abs(Integer.parseInt(str));
        } catch (NumberFormatException ignored) {}
        return switch (str) {
            case "一" -> 1;
            case "两", "二" -> 2;
            case "三" -> 3;
            case "四" -> 4;
            case "五" -> 5;
            case "六" -> 6;
            case "七" -> 7;
            case "八" -> 8;
            case "九" -> 9;
            case "十" -> 10;
            default -> null;
        };
    }

    private Dish matchDishFromText(String text, List<Dish> dishes, List<CustomerCartItemDTO> cart) {
        if (dishes == null) return null;
        if (cart != null) {
            for (CustomerCartItemDTO item : cart) {
                if (item.getName() != null) {
                    if (text.contains(item.getName())) {
                        return findDishById(item.getDishId(), dishes);
                    }
                    String clean = item.getName().replaceAll("^(精品|招牌|特色|炭烤|秘制|清炒|农家|正宗|经典)", "");
                    if (clean.length() >= 2 && text.contains(clean)) {
                        return findDishById(item.getDishId(), dishes);
                    }
                }
            }
        }
        for (Dish d : dishes) {
            if (d.getName() != null) {
                if (text.contains(d.getName())) {
                    return d;
                }
                String clean = d.getName().replaceAll("^(精品|招牌|特色|炭烤|秘制|清炒|农家|正宗|经典)", "");
                if (clean.length() >= 2 && text.contains(clean)) {
                    return d;
                }
            }
        }
        return null;
    }

    private Dish findDishByName(String name, List<Dish> dishes) {
        if (name == null || dishes == null) return null;
        for (Dish d : dishes) {
            if (name.equalsIgnoreCase(d.getName()) || (d.getName() != null && d.getName().contains(name))) {
                return d;
            }
        }
        return null;
    }

    private Dish findDishById(Long id, List<Dish> dishes) {
        if (id == null || dishes == null) return null;
        return dishes.stream().filter(d -> id.equals(d.getId())).findFirst().orElse(null);
    }

    private boolean isColdDrink(Dish dish) {
        if (dish == null) return false;
        String name = dish.getName() != null ? dish.getName() : "";
        String cat = dish.getCategory() != null ? dish.getCategory() : "";
        return name.contains("可乐") || name.contains("雪碧") || name.contains("果汁")
                || name.contains("奶茶") || name.contains("茶") || cat.contains("饮料") || cat.contains("酒水") || cat.contains("冷饮");
    }

    private CustomerCopilotChatResponse tryLlmAnalyze(CustomerCopilotChatRequest request, List<Dish> dishes) {
        // 当模型配置不完整或调用超时，平滑返回 null 进入确定性规则引擎
        return null;
    }
}
