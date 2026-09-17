package com.example.foodrecommend.dto.copilot;

public enum CustomerCopilotIntent {
    /** 购物车条目变动（加菜、减菜、删菜、设置数量、清空购物车） */
    CART_MUTATION,

    /** 菜品推荐与口味咨询（招牌菜、清淡、辣度、老少皆宜等） */
    RECOMMENDATION_QUERY,

    /** 店内服务协助（呼叫服务员、餐具、加水、纸巾、WiFi密码） */
    SERVICE_ASSISTANCE,

    /** 多轮澄清追问（温度、辣度、分量规格、模糊菜名歧义） */
    CLARIFICATION_NEEDED,

    /** 越界或无关请求友好兜底（天气、股票、闲聊） */
    OUT_OF_SCOPE_FALLBACK,

    /** 已下单拦截防卫（顾客意图减少已提交后厨的菜品，转为退菜申请） */
    SUBMITTED_ORDER_GUARD
}
