package cn.daxpay.open.channel.alipay.service.pay;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.AlipayConstants;
import com.alipay.api.AlipayResponse;
import com.alipay.api.domain.*;
import com.alipay.api.request.*;
import com.alipay.api.response.*;
import lombok.extern.slf4j.Slf4j;
import cn.daxpay.open.channel.alipay.config.AlipaySdkConfig;
import cn.daxpay.open.channel.alipay.enums.AlipayPayBodyType;
import cn.daxpay.open.channel.alipay.req.AlipayPayReq;
import cn.daxpay.open.channel.alipay.resp.AlipayPayResp;
import cn.daxpay.open.platform.common.i18n.util.I18nUtil;
import cn.daxpay.open.platform.common.util.PayUtil;
import cn.daxpay.open.platform.core.exception.ChannelErrorCode;
import cn.daxpay.open.platform.core.exception.ChannelServiceException;
import cn.daxpay.open.platform.core.exception.SdkCallException;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;
import java.util.Objects;

/// # 支付宝通道支付服务
///
/// 按 [AlipayPayReq.method] 分发到对应支付方式子方法:
/// 手机网站(WAP)、APP、电脑网站(PC)、扫码预下单(QR)、付款码(BARCODE)、小程序/JSAPI(JSAPI)。
@Slf4j
@Service
public class AlipayPayService {

    /// 支付宝网关成功响应码
    private static final String CODE_SUCCESS = "10000";
    /// 支付宝付款码"支付处理中"响应码(需主应用轮询确认最终状态)
    private static final String CODE_IN_PROCESS = "10003";
    /// 付款码支付场景
    private static final String SCENE_BAR_CODE = "bar_code";
    /// 小程序/JSAPI 支付产品码
    private static final String PRODUCT_JSAPI = "JSAPI_PAY";
    /// 支付宝买家ID前缀(2088 开头为支付宝用户ID)
    private static final String BUYER_ID_PREFIX = "2088";

    /// 支付宝过期时间格式(yyyy-MM-dd HH:mm:ss, 支付宝服务器时区 GMT+8)
    private static final DateTimeFormatter EXPIRE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /// 格式化关单时间为支付宝要求的北京时间字符串
    /// 主应用传入的 expireTime 为 UTC 偏移, 支付宝 time_expire 按服务器时区(GMT+8)解析, 需先转 +08:00 再格式化
    private static String formatExpire(OffsetDateTime expireTime) {
        return expireTime.withOffsetSameInstant(ZoneOffset.ofHours(8)).format(EXPIRE_FORMATTER);
    }

    /// 通道支付下单
    ///
    /// 金额单位转换: 请求中为分, 调用 SDK 时转为元(保留两位小数)。
    public AlipayPayResp pay(AlipayPayReq req) {
        log.info("支付宝通道收到支付请求: outTradeNo={}, amount={}, subject={}, method={}",
                req.getOutTradeNo(), req.getAmount(), req.getSubject(), req.getMethod());

        AlipayClient client = AlipaySdkConfig.buildClient(req.getCredential());
        // 金额单位转换: 请求中为分(整型), 调用支付宝 SDK 需转为元(保留两位小数)
        String amount = PayUtil.conversionFenToYuan(req.getAmount()).toPlainString();
        AlipayPayResp resp = new AlipayPayResp();
        resp.setOutTradeNo(req.getOutTradeNo());
        // 默认未终态完成, 仅 BARCODE 付款码同步成功时覆盖为 true
        resp.setComplete(false);
        try {
            switch (req.getMethod()) {
                case WAP -> payWap(client, req, amount, resp);
                case APP -> payApp(client, req, amount, resp);
                case PC -> payPc(client, req, amount, resp);
                case QR -> payQr(client, req, amount, resp);
                case BARCODE -> payBarcode(client, req, amount, resp);
                case JSAPI -> payJsapi(client, req, amount, resp);
            }
        } catch (ChannelServiceException e) {
            // 业务异常直接透传, 避免被包装成 SDK 调用异常
            throw e;
        } catch (AlipayApiException e) {
            // SDK 调用异常(网络/签名等), 保留支付宝原始错误信息, 避免丢码
            throw new ChannelServiceException(ChannelErrorCode.SDK_CALL_FAILED.getCode(),
                    "channel.error.alipayPayCallFailed", e.getErrMsg());
        } catch (Exception e) {
            throw new SdkCallException(e.getMessage(), e);
        }
        return resp;
    }

    /// 手机网站支付(WAP, QUICK_WAP_WAY)
    ///
    /// 通过 GET 方式返回可直接跳转的支付链接, 前端 `location.href` 即可, 无需整页渲染表单。
    private void payWap(AlipayClient client, AlipayPayReq req, String amount, AlipayPayResp resp) throws AlipayApiException {
        var request = new AlipayTradeWapPayRequest();
        var model = new AlipayTradeWapPayModel();
        model.setOutTradeNo(req.getOutTradeNo());
        model.setTotalAmount(amount);
        model.setSubject(req.getSubject());
        model.setBody(req.getBody());
        // 商品明细: 映射支付宝 goods_detail(price 由分转元), 空则不上送
        applyGoodsDetail(model, req);
        model.setProductCode("QUICK_WAP_WAY");
        // 分账订单: 透传 royalty_freeze=true 冻结分账资金
        applyAllocation(model, req);
        request.setBizModel(model);
        // 服务商模式: 注入应用授权令牌
        if (StrUtil.isNotBlank(req.getCredential().getAppAuthToken())) {
            request.putOtherTextParam(AlipayConstants.APP_AUTH_TOKEN, req.getCredential().getAppAuthToken());
        }
        if (StrUtil.isNotBlank(req.getNotifyUrl())) {
            request.setNotifyUrl(req.getNotifyUrl());
        }
        // 同步跳转地址: 支付完成后浏览器带回此地址(平台 H5 结果页), 仅 WAP 网页支付生效
        if (StrUtil.isNotBlank(req.getReturnUrl())) {
            request.setReturnUrl(req.getReturnUrl());
        }
        if (Objects.nonNull(req.getExpireTime())) {
            model.setTimeExpire(formatExpire(req.getExpireTime()));
        }
        // GET 方式返回可直接跳转的 URL
        AlipayTradeWapPayResponse alipayResp = client.pageExecute(request, "GET");
        verifySuccess(alipayResp);
        resp.setPayBody(alipayResp.getBody());
        resp.setPayBodyType(AlipayPayBodyType.LINK);
    }

    /// APP 支付(QUICK_MSECURITY_PAY)
    ///
    /// 返回订单串(orderStr), 由客户端 SDK 唤起支付宝 APP 完成支付。
    private void payApp(AlipayClient client, AlipayPayReq req, String amount, AlipayPayResp resp) throws AlipayApiException {
        var request = new AlipayTradeAppPayRequest();
        var model = new AlipayTradeAppPayModel();
        model.setOutTradeNo(req.getOutTradeNo());
        model.setTotalAmount(amount);
        model.setSubject(req.getSubject());
        model.setBody(req.getBody());
        // 商品明细: 映射支付宝 goods_detail(price 由分转元), 空则不上送
        applyGoodsDetail(model, req);
        model.setProductCode("QUICK_MSECURITY_PAY");
        // 分账订单: 透传 royalty_freeze=true 冻结分账资金
        applyAllocation(model, req);
        request.setBizModel(model);
        // 服务商模式: 注入应用授权令牌
        if (StrUtil.isNotBlank(req.getCredential().getAppAuthToken())) {
            request.putOtherTextParam(AlipayConstants.APP_AUTH_TOKEN, req.getCredential().getAppAuthToken());
        }
        if (StrUtil.isNotBlank(req.getNotifyUrl())) {
            request.setNotifyUrl(req.getNotifyUrl());
        }
        if (Objects.nonNull(req.getExpireTime())) {
            model.setTimeExpire(formatExpire(req.getExpireTime()));
        }
        AlipayTradeAppPayResponse alipayResp = client.sdkExecute(request);
        verifySuccess(alipayResp);
        resp.setPayBody(alipayResp.getBody());
        resp.setPayBodyType(AlipayPayBodyType.ORDER_STR);
    }

    /// 电脑网站支付(PC, FAST_INSTANT_TRADE_PAY)
    ///
    /// 通过 GET 方式返回可直接跳转的支付链接, 前端 `location.href` 即可, 无需整页渲染表单。
    private void payPc(AlipayClient client, AlipayPayReq req, String amount, AlipayPayResp resp) throws AlipayApiException {
        var request = new AlipayTradePagePayRequest();
        var model = new AlipayTradePagePayModel();
        model.setOutTradeNo(req.getOutTradeNo());
        model.setTotalAmount(amount);
        model.setSubject(req.getSubject());
        model.setBody(req.getBody());
        // 商品明细: 映射支付宝 goods_detail(price 由分转元), 空则不上送
        applyGoodsDetail(model, req);
        model.setProductCode("FAST_INSTANT_TRADE_PAY");
        // 分账订单: 透传 royalty_freeze=true 冻结分账资金
        applyAllocation(model, req);
        request.setBizModel(model);
        // 服务商模式: 注入应用授权令牌
        if (StrUtil.isNotBlank(req.getCredential().getAppAuthToken())) {
            request.putOtherTextParam(AlipayConstants.APP_AUTH_TOKEN, req.getCredential().getAppAuthToken());
        }
        if (StrUtil.isNotBlank(req.getNotifyUrl())) {
            request.setNotifyUrl(req.getNotifyUrl());
        }
        // 同步跳转地址: 支付完成后浏览器带回此地址(平台 H5 结果页), 仅 PC 网页支付生效
        if (StrUtil.isNotBlank(req.getReturnUrl())) {
            request.setReturnUrl(req.getReturnUrl());
        }
        if (Objects.nonNull(req.getExpireTime())) {
            model.setTimeExpire(formatExpire(req.getExpireTime()));
        }
        // GET 方式返回可直接跳转的 URL
        AlipayTradePagePayResponse alipayResp = client.pageExecute(request, "GET");
        verifySuccess(alipayResp);
        resp.setPayBody(alipayResp.getBody());
        resp.setPayBodyType(AlipayPayBodyType.LINK);
    }

    /// 扫码预下单(QR, precreate)
    ///
    /// 返回二维码内容(qrCode), 由前端渲染成二维码供用户扫码支付。
    private void payQr(AlipayClient client, AlipayPayReq req, String amount, AlipayPayResp resp) throws AlipayApiException {
        var request = new AlipayTradePrecreateRequest();
        var model = new AlipayTradePrecreateModel();
        model.setOutTradeNo(req.getOutTradeNo());
        model.setTotalAmount(amount);
        model.setSubject(req.getSubject());
        model.setBody(req.getBody());
        // 商品明细: 映射支付宝 goods_detail(price 由分转元), 空则不上送
        applyGoodsDetail(model, req);
        // 分账订单: 透传 royalty_freeze=true 冻结分账资金
        applyAllocation(model, req);
        request.setBizModel(model);
        // 服务商模式: 注入应用授权令牌
        if (StrUtil.isNotBlank(req.getCredential().getAppAuthToken())) {
            request.putOtherTextParam(AlipayConstants.APP_AUTH_TOKEN, req.getCredential().getAppAuthToken());
        }
        if (StrUtil.isNotBlank(req.getNotifyUrl())) {
            request.setNotifyUrl(req.getNotifyUrl());
        }
        if (Objects.nonNull(req.getExpireTime())) {
            model.setTimeExpire(formatExpire(req.getExpireTime()));
        }
        AlipayTradePrecreateResponse alipayResp = AlipaySdkConfig.execute(client, req.getCredential(), request);
        verifySuccess(alipayResp);
        resp.setPayBody(alipayResp.getQrCode());
        resp.setPayBodyType(AlipayPayBodyType.QR_CODE);
    }

    /// 付款码支付(BARCODE, 当面付 bar_code 场景)
    ///
    /// 同步扣款: `code=10000` 直接成功(complete=true); `code=10003` 支付处理中(需主应用轮询); 其他抛业务异常。
    private void payBarcode(AlipayClient client, AlipayPayReq req, String amount, AlipayPayResp resp) throws AlipayApiException {
        var request = new AlipayTradePayRequest();
        var model = new AlipayTradePayModel();
        model.setOutTradeNo(req.getOutTradeNo());
        model.setTotalAmount(amount);
        model.setSubject(req.getSubject());
        model.setBody(req.getBody());
        // 商品明细: 映射支付宝 goods_detail(price 由分转元), 空则不上送
        applyGoodsDetail(model, req);
        model.setScene(SCENE_BAR_CODE);
        model.setAuthCode(req.getAuthCode());
        // 分账订单: 透传 royalty_freeze=true 冻结分账资金
        applyAllocation(model, req);
        request.setBizModel(model);
        // 服务商模式: 注入应用授权令牌
        if (StrUtil.isNotBlank(req.getCredential().getAppAuthToken())) {
            request.putOtherTextParam(AlipayConstants.APP_AUTH_TOKEN, req.getCredential().getAppAuthToken());
        }
        if (StrUtil.isNotBlank(req.getNotifyUrl())) {
            request.setNotifyUrl(req.getNotifyUrl());
        }
        if (Objects.nonNull(req.getExpireTime())) {
            model.setTimeExpire(formatExpire(req.getExpireTime()));
        }
        AlipayTradePayResponse alipayResp = AlipaySdkConfig.execute(client, req.getCredential(), request);
        String code = alipayResp.getCode();
        // 支付成功, 记录完成信息
        if (CODE_SUCCESS.equals(code)) {
            resp.setTradeNo(alipayResp.getTradeNo());
            resp.setComplete(true);
            Date gmtPayment = alipayResp.getGmtPayment();
            if (Objects.nonNull(gmtPayment)) {
                resp.setFinishTime(OffsetDateTime.ofInstant(gmtPayment.toInstant(), ZoneId.systemDefault()));
            }
            // 金额(元转分)
            resp.setTotalAmount(toFen(alipayResp.getTotalAmount()));
            resp.setBuyerPayAmount(toFen(alipayResp.getBuyerPayAmount()));
            resp.setReceiptAmount(toFen(alipayResp.getReceiptAmount()));
            // 用户标识
            resp.setBuyerUserId(alipayResp.getBuyerUserId());
            resp.setBuyerOpenId(alipayResp.getBuyerOpenId());
        }
        // 非支付处理中(10003)的响应码, 进行错误校验(成功码 10000 时 isSuccess 为 true 不会抛异常)
        if (!CODE_IN_PROCESS.equals(code)) {
            verifySuccess(alipayResp);
        }
    }

    /// 小程序/JSAPI 支付(JSAPI_PAY, `alipay.trade.create` 接口)
    ///
    /// 返回支付宝交易号(tradeNo), 由小程序 SDK 调起支付。
    /// 买家标识 openId: `2088` 开头为支付宝用户ID(buyer_id), 否则为小程序 openid, 按
    /// 小程序应用(op_app_id)与调用方应用(credential.aliAppId)是否一致选用 buyer_open_id / op_buyer_open_id。
    private void payJsapi(AlipayClient client, AlipayPayReq req, String amount, AlipayPayResp resp) throws AlipayApiException {
        // 小程序应用ID为 JSAPI_PAY 场景的必填项: 缺失时支付宝网关仅返回"op_app_id不能为空",
        // 无法定位到配置层, 故在下单前拦截并给出可操作的业务错误
        if (StrUtil.isBlank(req.getOpAppId())) {
            throw new ChannelServiceException(ChannelErrorCode.VALIDATE_PARAMS.getCode(),
                    "channel.error.alipayOpAppIdRequired");
        }
        var request = new AlipayTradeCreateRequest();
        var model = new AlipayTradeCreateModel();
        model.setOutTradeNo(req.getOutTradeNo());
        model.setTotalAmount(amount);
        model.setSubject(req.getSubject());
        model.setBody(req.getBody());
        // 商品明细: 映射支付宝 goods_detail(price 由分转元), 空则不上送
        applyGoodsDetail(model, req);
        model.setProductCode(PRODUCT_JSAPI);
        // 小程序应用ID: 最终唤起收银台支付所在的小程序 appId
        model.setOpAppId(req.getOpAppId());
        // 买家标识: 2088 开头是支付宝用户ID, 否则为小程序 openid
        String openId = req.getOpenId();
        if (StrUtil.startWith(openId, BUYER_ID_PREFIX)) {
            model.setBuyerId(openId);
        } else if (StrUtil.equals(req.getOpAppId(), req.getCredential().getAliAppId())) {
            // 小程序应用与调用方应用一致(直连商户自有小程序): 买家标识属本应用, 用 buyer_open_id
            model.setBuyerOpenId(openId);
        } else {
            // 小程序应用与调用方应用不一致(服务商代调用/平台统一收银小程序): 用 op_buyer_open_id
            model.setOpBuyerOpenId(openId);
        }
        // 分账订单: 透传 royalty_freeze=true 冻结分账资金
        applyAllocation(model, req);
        request.setBizModel(model);
        // 服务商模式: 注入应用授权令牌
        if (StrUtil.isNotBlank(req.getCredential().getAppAuthToken())) {
            request.putOtherTextParam(AlipayConstants.APP_AUTH_TOKEN, req.getCredential().getAppAuthToken());
        }
        if (StrUtil.isNotBlank(req.getNotifyUrl())) {
            request.setNotifyUrl(req.getNotifyUrl());
        }
        if (Objects.nonNull(req.getExpireTime())) {
            model.setTimeExpire(formatExpire(req.getExpireTime()));
        }
        AlipayTradeCreateResponse alipayResp = AlipaySdkConfig.execute(client, req.getCredential(), request);
        verifySuccess(alipayResp);
        resp.setTradeNo(alipayResp.getTradeNo());
        resp.setPayBody(alipayResp.getTradeNo());
        resp.setPayBodyType(AlipayPayBodyType.IDENTIFIER);
    }

    /// 元字符串转分(Long), 空白返回 null
    private static Long toFen(String yuan) {
        if (StrUtil.isBlank(yuan)) {
            return null;
        }
        return (long) PayUtil.conversionYuanToFenHalfUp(yuan);
    }

    /// 分账订单标识透传: 构建 ExtendParams 并设置到各支付 Model 上
    ///
    /// 支付宝各支付方式 Model(AlipayTradeWapPayModel 等)均有 setExtendParams 方法但无公共接口,
    /// 此处按运行时类型反射调用, 统一收敛分账标识透传逻辑。
    /// 非 allocation 订单或无 setExtendParams 方法的 Model 静默跳过。
    private static void applyAllocation(Object model, AlipayPayReq req) {
        if (!Boolean.TRUE.equals(req.getAllocation())) {
            return;
        }
        try {
            var method = model.getClass().getMethod("setExtendParams", ExtendParams.class);
            ExtendParams extendParams = new ExtendParams();
            extendParams.setRoyaltyFreeze(Boolean.TRUE.toString());
            method.invoke(model, extendParams);
        } catch (NoSuchMethodException e) {
            // 该 Model 无 setExtendParams 方法(不应发生), 静默跳过
        } catch (Exception e) {
            throw new SdkCallException("设置分账标识失败: " + e.getMessage(), e);
        }
    }

    /// 商品明细透传: 平台明细映射为支付宝 goods_detail, 并设置到各支付 Model
    ///
    /// 支付宝各支付方式 Model(AlipayTradeWapPayModel 等)均有 setGoodsDetail 方法但无公共接口,
    /// 此处与 [#applyAllocation] 同款按运行时类型反射调用。
    /// 平台单价单位为分, 支付宝 price 单位为元, 转换后按两位小数字面量上送。
    /// 明细为空不上送; 该 Model 无 setGoodsDetail 方法时静默跳过。
    private static void applyGoodsDetail(Object model, AlipayPayReq req) {
        if (CollUtil.isEmpty(req.getGoodsDetail())) {
            return;
        }
        List<GoodsDetail> details = req.getGoodsDetail().stream().map(item -> {
            var detail = new GoodsDetail();
            detail.setGoodsId(item.getGoodsId());
            detail.setGoodsName(item.getGoodsName());
            if (item.getQuantity() != null) {
                detail.setQuantity(item.getQuantity().longValue());
            }
            // 平台单价为分, 支付宝要求元(两位小数字符串)
            if (item.getUnitPrice() != null) {
                detail.setPrice(PayUtil.conversionFenToYuan(item.getUnitPrice()).toPlainString());
            }
            // 可选字段: 商品分类/描述/展示链接映射支付宝对应参数
            if (StrUtil.isNotBlank(item.getCategory())) {
                detail.setGoodsCategory(item.getCategory());
            }
            if (StrUtil.isNotBlank(item.getDescription())) {
                detail.setBody(item.getDescription());
            }
            if (StrUtil.isNotBlank(item.getShowUrl())) {
                detail.setShowUrl(item.getShowUrl());
            }
            return detail;
        }).toList();
        try {
            var method = model.getClass().getMethod("setGoodsDetail", List.class);
            method.invoke(model, details);
        } catch (NoSuchMethodException e) {
            // 该 Model 无 setGoodsDetail 方法(不应发生), 静默跳过
        } catch (Exception e) {
            // 反射设置失败: 归入 SDK 调用失败并保留原始异常, 文案走 i18n(设置支付宝商品明细失败)
            throw new SdkCallException(I18nUtil.get("channel.error.alipayGoodsDetailSetFailed", e.getMessage()), e);
        }
    }

    /// 校验支付宝响应是否成功, 失败则抛业务异常(保留 subCode/subMsg 错误信息)
    ///
    /// 交易已存在/付款码已使用(ACQ.TRADE_HAS_SUCCESS 等): 实际可能是之前请求已成功, 结果未知,
    /// 抛 RESULT_UNKNOWN 由主应用保持处理中并查单确认, 避免误判 FAIL 资金悬挂。
    private void verifySuccess(AlipayResponse alipayResponse) {
        if (!alipayResponse.isSuccess()) {
            String errorMsg = StrUtil.blankToDefault(alipayResponse.getSubMsg(), alipayResponse.getMsg());
            log.error("支付宝支付失败: code={}, subCode={}, subMsg={}",
                    alipayResponse.getCode(), alipayResponse.getSubCode(), alipayResponse.getSubMsg());
            if (Objects.equals(alipayResponse.getSubCode(), "ACQ.TRADE_HAS_SUCCESS")) {
                throw new ChannelServiceException(ChannelErrorCode.RESULT_UNKNOWN.getCode(),
                        "channel.error.alipayPayResultUnknown", errorMsg);
            }
            throw new ChannelServiceException(ChannelErrorCode.SDK_CALL_FAILED.getCode(),
                    "channel.error.alipayPayCallFailed", errorMsg);
        }
    }
}
