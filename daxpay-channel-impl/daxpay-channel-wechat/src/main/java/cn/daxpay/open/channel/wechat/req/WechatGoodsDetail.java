package cn.daxpay.open.channel.wechat.req;

import lombok.Data;

/// # 微信通道商品明细
///
/// 由主应用 [WechatPayReq#goodsDetail] 透传, 与平台 `GoodsDetail` 字段对齐;
/// 子应用调用微信 V3 下单时映射为 detail.goods_detail(单价单位分)。
@Data
public class WechatGoodsDetail {

    /// 商户侧商品编码(映射微信 merchant_goods_id)
    private String goodsId;

    /// 商品名称(映射微信 goods_name)
    private String goodsName;

    /// 商品数量(映射微信 quantity)
    private Integer quantity;

    /// 商品单价(单位: 分, 映射微信 unit_price)
    private Long unitPrice;

    /// 商品分类(微信 detail.goods_detail 无对应字段, 不参与上送)
    private String category;

    /// 商品描述(微信 detail.goods_detail 无对应字段, 不参与上送)
    private String description;

    /// 商品展示链接(微信 detail.goods_detail 无对应字段, 不参与上送)
    private String showUrl;
}
