package com.example.foodrecommend.dto.copilot;

public enum CustomerCopilotIntent {
    /** 购物车条目变动（加菜、减菜、删菜、设置数量、清空购物车） */
    CART_MUTATION,

    /** 购物车状态查询（查看当前购物车菜品、总价、件数） */
    CART_QUERY,

    /** 菜品推荐与口味咨询（招牌菜、清淡、辣度、老少皆宜、低脂高蛋白等） */
    RECOMMENDATION_QUERY,

    /** 单品信息与价格/用料查询（某菜多少钱、有什么原料） */
    DISH_INQUIRY,

    /** 订单与出餐进度查询（后厨在做吗、催单、查看已点订单明细） */
    ORDER_STATUS_QUERY,

    /** 结账与买单服务（申请买单、查看账单） */
    CHECKOUT_QUERY,

    /** 店内服务协助（呼叫服务员、餐具、加水、纸巾、WiFi密码、打包盒） */
    SERVICE_ASSISTANCE,

    /** 就餐后评价服务（评价菜品、提交反馈） */
    REVIEW_FEEDBACK,

    /** 多轮澄清追问（温度、辣度、分量规格、模糊菜名歧义） */
    CLARIFICATION_NEEDED,

    /** 越界或无关请求友好兜底（天气、股票、闲聊） */
    OUT_OF_SCOPE_FALLBACK,

    /** 已下单拦截防卫（顾客意图减少已提交后厨的菜品，转为退菜申请） */
    SUBMITTED_ORDER_GUARD,

    /** 健康禁忌与特殊体质就餐咨询（肚子不舒服、肠胃炎、阑尾炎、胃痛、痛风、感冒、孕妇、清淡等） */
    HEALTH_DIETARY_ADVISORY
}
