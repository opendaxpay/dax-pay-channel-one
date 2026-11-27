package cn.daxpay.open.channel.alipay.req;

import lombok.Data;

/// # 支付宝通道商品明细
///
/// 由主应用 [AlipayPayReq#goodsDetail] 透传, 与平台 `GoodsDetail` 字段对齐;
/// 子应用调用支付宝 SDK 时映射为 goods_detail(price 由分转为元)。
@Data
public class AlipayGoodsDetail {

    /// 商户侧商品编码(映射支付宝 goods_id)
    private String goodsId;

    /// 商品名称(映射支付宝 goods_name)
    private String goodsName;

    /// 商品数量(映射支付宝 quantity)
    private Integer quantity;

    /// 商品单价(单位: 分, 映射支付宝 price 时转为元)
    private Long unitPrice;

    /// 商品分类(映射支付宝 goods_category)
    private String category;

    /// 商品描述(映射支付宝 body)
    private String description;

    /// 商品展示链接(映射支付宝 show_url)
    private String showUrl;
}
