package cn.daxpay.open.channel.wechat.service.callback;

import cn.daxpay.open.channel.wechat.code.WechatCallbackFailType;
import cn.daxpay.open.channel.wechat.config.WechatSdkConfig;
import cn.daxpay.open.channel.wechat.req.WechatCallbackParseReq;
import cn.daxpay.open.channel.wechat.resp.WechatCallbackParseResp;
import cn.daxpay.open.channel.wechat.resp.WechatComplaintCallbackParseResp;
import cn.daxpay.open.channel.wechat.resp.WechatTransferCallbackParseResp;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.github.binarywang.wxpay.bean.notify.ComplaintNotifyResult;
import com.github.binarywang.wxpay.bean.notify.SignatureHeader;
import com.github.binarywang.wxpay.bean.notify.WxPayNotifyV3Result;
import com.github.binarywang.wxpay.bean.notify.WxPayRefundNotifyV3Result;
import com.github.binarywang.wxpay.bean.transfer.TransferBillsNotifyResult;
import com.github.binarywang.wxpay.service.WxPayService;
import com.github.binarywang.wxpay.v3.auth.Verifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/// # 微信回调验签解析服务
///
/// 主应用接收到微信异步通知后, 将原始 header + body + 凭证转发到本服务,
/// 使用 WxJava [WxPayService] 的 parseOrderNotifyV3Result / parseRefundNotifyV3Result
/// 完成平台证书验签与 AES 解密。
@Slf4j
@Service
public class WechatCallbackParseService {

    /// 解析支付回调(验签 + 解密)
    ///
    /// 分步处理以便区分失败原因: 构建服务 → 构建验签器 → 显式验签 → 报文结构检查 → SDK 解密解析。
    public WechatCallbackParseResp parsePay(WechatCallbackParseReq req) {
        // 1. 构建回调服务: 凭证缺项或私钥格式非法
        WxPayService service;
        try {
            // 回调验签不依赖 appId, 用宽松构建(无需通道应用)
            service = WechatSdkConfig.buildCallbackService(req.getCredential());
        } catch (Exception e) {
            log.error("微信支付回调处理失败: failType={}", WechatCallbackFailType.CONFIG, e);
            return this.fail(req, WechatCallbackFailType.CONFIG, this.rootMsg(e));
        }
        // 2. 构建验签器: 平台证书下载/APIv3 密钥/支付公钥配置异常均在此步暴露
        Verifier verifier;
        try {
            verifier = service.getConfig().getVerifier();
        } catch (Exception e) {
            log.error("微信支付回调处理失败: failType={}", WechatCallbackFailType.CREDENTIAL, e);
            return this.fail(req, WechatCallbackFailType.CREDENTIAL, this.rootMsg(e));
        }
        if (Objects.isNull(verifier)) {
            log.error("微信支付回调处理失败: failType={}, failMsg=未配置平台证书/支付公钥", WechatCallbackFailType.CREDENTIAL);
            return this.fail(req, WechatCallbackFailType.CREDENTIAL, "未配置平台证书/支付公钥");
        }
        // 3. 显式验签(与 SDK 内部算法一致), 区分签名失败与解密失败
        SignatureHeader header = this.buildHeader(req);
        try {
            String signStr = header.getTimeStamp() + "\n" + header.getNonce() + "\n" + req.getBody() + "\n";
            boolean signPassed = verifier.verify(header.getSerial(),
                    signStr.getBytes(StandardCharsets.UTF_8), header.getSignature());
            if (!signPassed) {
                log.error("微信支付回调处理失败: failType={}, failMsg=签名与平台证书/支付公钥不匹配", WechatCallbackFailType.SIGN);
                return this.fail(req, WechatCallbackFailType.SIGN, "签名与平台证书/支付公钥不匹配");
            }
        } catch (Exception e) {
            log.error("微信支付回调处理失败: failType={}", WechatCallbackFailType.SIGN, e);
            return this.fail(req, WechatCallbackFailType.SIGN, this.rootMsg(e));
        }
        // 4. 明文报文结构检查(验签通过后、SDK 解析前), 同时提取通知ID与事件类型
        JSONObject bodyObj;
        try {
            bodyObj = JSONUtil.parseObj(req.getBody());
        } catch (Exception e) {
            log.error("微信支付回调处理失败: failType={}", WechatCallbackFailType.PARSE, e);
            return this.fail(req, WechatCallbackFailType.PARSE, "回调 body 不是合法 JSON: " + this.rootMsg(e));
        }
        JSONObject resource;
        try {
            resource = bodyObj.getJSONObject("resource");
        } catch (Exception e) {
            log.error("微信支付回调处理失败: failType={}", WechatCallbackFailType.PARSE, e);
            return this.fail(req, WechatCallbackFailType.PARSE, "回调 body 的 resource 节点不是对象");
        }
        if (Objects.isNull(resource) || StrUtil.isBlank(resource.getStr("ciphertext"))
                || StrUtil.isBlank(resource.getStr("nonce"))) {
            log.error("微信支付回调处理失败: failType={}, failMsg=缺少 resource.ciphertext / resource.nonce", WechatCallbackFailType.PARSE);
            return this.fail(req, WechatCallbackFailType.PARSE, "缺少 resource.ciphertext / resource.nonce");
        }
        String notifyId = bodyObj.getStr("id");
        String eventType = bodyObj.getStr("event_type");
        // 5. SDK 解析: 验签已通过, 此处失败即 AES-GCM 解密失败(APIv3 密钥不一致)
        try {
            WxPayNotifyV3Result notifyResult = service.parseOrderNotifyV3Result(req.getBody(), header);
            // 解密后的业务数据在 getResult() 中
            WxPayNotifyV3Result.DecryptNotifyResult result = notifyResult.getResult();
            WechatCallbackParseResp resp = new WechatCallbackParseResp()
                    .setVerified(true)
                    .setTradeType("PAY")
                    .setOutTradeNo(result.getOutTradeNo())
                    .setTransactionId(result.getTransactionId())
                    .setTradeState(result.getTradeState())
                    .setSuccessTime(result.getSuccessTime())
                    .setNotifyId(notifyId)
                    .setEventType(eventType);
            if (Objects.nonNull(result.getAmount())) {
                resp.setAmount(result.getAmount().getTotal().longValue());
            }
            if (Objects.nonNull(result.getPayer())) {
                resp.setOpenid(result.getPayer().getOpenid());
            }
            return resp;
        } catch (Exception e) {
            log.error("微信支付回调处理失败: failType={}", WechatCallbackFailType.DECRYPT, e);
            return this.fail(req, WechatCallbackFailType.DECRYPT, this.rootMsg(e));
        }
    }

    /// 解析退款回调(验签 + 解密)
    ///
    /// 分步处理以便区分失败原因: 构建服务 → 构建验签器 → 显式验签 → 报文结构检查 → SDK 解密解析。
    public WechatCallbackParseResp parseRefund(WechatCallbackParseReq req) {
        // 1. 构建回调服务: 凭证缺项或私钥格式非法
        WxPayService service;
        try {
            // 回调验签不依赖 appId, 用宽松构建(无需通道应用)
            service = WechatSdkConfig.buildCallbackService(req.getCredential());
        } catch (Exception e) {
            log.error("微信退款回调处理失败: failType={}", WechatCallbackFailType.CONFIG, e);
            return this.fail(req, WechatCallbackFailType.CONFIG, this.rootMsg(e));
        }
        // 2. 构建验签器: 平台证书下载/APIv3 密钥/支付公钥配置异常均在此步暴露
        Verifier verifier;
        try {
            verifier = service.getConfig().getVerifier();
        } catch (Exception e) {
            log.error("微信退款回调处理失败: failType={}", WechatCallbackFailType.CREDENTIAL, e);
            return this.fail(req, WechatCallbackFailType.CREDENTIAL, this.rootMsg(e));
        }
        if (Objects.isNull(verifier)) {
            log.error("微信退款回调处理失败: failType={}, failMsg=未配置平台证书/支付公钥", WechatCallbackFailType.CREDENTIAL);
            return this.fail(req, WechatCallbackFailType.CREDENTIAL, "未配置平台证书/支付公钥");
        }
        // 3. 显式验签(与 SDK 内部算法一致), 区分签名失败与解密失败
        SignatureHeader header = this.buildHeader(req);
        try {
            String signStr = header.getTimeStamp() + "\n" + header.getNonce() + "\n" + req.getBody() + "\n";
            boolean signPassed = verifier.verify(header.getSerial(),
                    signStr.getBytes(StandardCharsets.UTF_8), header.getSignature());
            if (!signPassed) {
                log.error("微信退款回调处理失败: failType={}, failMsg=签名与平台证书/支付公钥不匹配", WechatCallbackFailType.SIGN);
                return this.fail(req, WechatCallbackFailType.SIGN, "签名与平台证书/支付公钥不匹配");
            }
        } catch (Exception e) {
            log.error("微信退款回调处理失败: failType={}", WechatCallbackFailType.SIGN, e);
            return this.fail(req, WechatCallbackFailType.SIGN, this.rootMsg(e));
        }
        // 4. 明文报文结构检查(验签通过后、SDK 解析前), 同时提取通知ID与事件类型
        JSONObject bodyObj;
        try {
            bodyObj = JSONUtil.parseObj(req.getBody());
        } catch (Exception e) {
            log.error("微信退款回调处理失败: failType={}", WechatCallbackFailType.PARSE, e);
            return this.fail(req, WechatCallbackFailType.PARSE, "回调 body 不是合法 JSON: " + this.rootMsg(e));
        }
        JSONObject resource;
        try {
            resource = bodyObj.getJSONObject("resource");
        } catch (Exception e) {
            log.error("微信退款回调处理失败: failType={}", WechatCallbackFailType.PARSE, e);
            return this.fail(req, WechatCallbackFailType.PARSE, "回调 body 的 resource 节点不是对象");
        }
        if (Objects.isNull(resource) || StrUtil.isBlank(resource.getStr("ciphertext"))
                || StrUtil.isBlank(resource.getStr("nonce"))) {
            log.error("微信退款回调处理失败: failType={}, failMsg=缺少 resource.ciphertext / resource.nonce", WechatCallbackFailType.PARSE);
            return this.fail(req, WechatCallbackFailType.PARSE, "缺少 resource.ciphertext / resource.nonce");
        }
        String notifyId = bodyObj.getStr("id");
        String eventType = bodyObj.getStr("event_type");
        // 5. SDK 解析: 验签已通过, 此处失败即 AES-GCM 解密失败(APIv3 密钥不一致)
        try {
            WxPayRefundNotifyV3Result notifyResult = service.parseRefundNotifyV3Result(req.getBody(), header);
            // 解密后的业务数据在 getResult() 中
            WxPayRefundNotifyV3Result.DecryptNotifyResult result = notifyResult.getResult();
            WechatCallbackParseResp resp = new WechatCallbackParseResp()
                    .setVerified(true)
                    .setTradeType("REFUND")
                    .setOutRefundNo(result.getOutRefundNo())
                    .setRefundId(result.getRefundId())
                    .setRefundStatus(result.getRefundStatus())
                    .setSuccessTime(result.getSuccessTime())
                    .setNotifyId(notifyId)
                    .setEventType(eventType);
            if (Objects.nonNull(result.getAmount())) {
                resp.setAmount(result.getAmount().getRefund().longValue());
            }
            return resp;
        } catch (Exception e) {
            log.error("微信退款回调处理失败: failType={}", WechatCallbackFailType.DECRYPT, e);
            return this.fail(req, WechatCallbackFailType.DECRYPT, this.rootMsg(e));
        }
    }

    /// 解析转账回调(验签 + 解密)
    ///
    /// 商家转账到零钱 V3 异步通知, 调用 [WxPayService#getTransferService] 的
    /// parseTransferBillsNotifyResult 完成平台证书验签与 AES 解密。
    /// 分步处理以便区分失败原因: 构建服务 → 构建验签器 → 显式验签 → 报文结构检查 → SDK 解密解析。
    public WechatTransferCallbackParseResp parseTransfer(WechatCallbackParseReq req) {
        // 1. 构建回调服务: 凭证缺项或私钥格式非法
        WxPayService service;
        try {
            // 回调验签不依赖 appId, 用宽松构建(无需通道应用)
            service = WechatSdkConfig.buildCallbackService(req.getCredential());
        } catch (Exception e) {
            log.error("微信转账回调处理失败: failType={}", WechatCallbackFailType.CONFIG, e);
            return this.failTransfer(req, WechatCallbackFailType.CONFIG, this.rootMsg(e));
        }
        // 2. 构建验签器: 平台证书下载/APIv3 密钥/支付公钥配置异常均在此步暴露
        Verifier verifier;
        try {
            verifier = service.getConfig().getVerifier();
        } catch (Exception e) {
            log.error("微信转账回调处理失败: failType={}", WechatCallbackFailType.CREDENTIAL, e);
            return this.failTransfer(req, WechatCallbackFailType.CREDENTIAL, this.rootMsg(e));
        }
        if (Objects.isNull(verifier)) {
            log.error("微信转账回调处理失败: failType={}, failMsg=未配置平台证书/支付公钥", WechatCallbackFailType.CREDENTIAL);
            return this.failTransfer(req, WechatCallbackFailType.CREDENTIAL, "未配置平台证书/支付公钥");
        }
        // 3. 显式验签(与 SDK 内部算法一致), 区分签名失败与解密失败
        SignatureHeader header = this.buildHeader(req);
        try {
            String signStr = header.getTimeStamp() + "\n" + header.getNonce() + "\n" + req.getBody() + "\n";
            boolean signPassed = verifier.verify(header.getSerial(),
                    signStr.getBytes(StandardCharsets.UTF_8), header.getSignature());
            if (!signPassed) {
                log.error("微信转账回调处理失败: failType={}, failMsg=签名与平台证书/支付公钥不匹配", WechatCallbackFailType.SIGN);
                return this.failTransfer(req, WechatCallbackFailType.SIGN, "签名与平台证书/支付公钥不匹配");
            }
        } catch (Exception e) {
            log.error("微信转账回调处理失败: failType={}", WechatCallbackFailType.SIGN, e);
            return this.failTransfer(req, WechatCallbackFailType.SIGN, this.rootMsg(e));
        }
        // 4. 明文报文结构检查(验签通过后、SDK 解析前), 同时提取通知ID与事件类型
        JSONObject bodyObj;
        try {
            bodyObj = JSONUtil.parseObj(req.getBody());
        } catch (Exception e) {
            log.error("微信转账回调处理失败: failType={}", WechatCallbackFailType.PARSE, e);
            return this.failTransfer(req, WechatCallbackFailType.PARSE, "回调 body 不是合法 JSON: " + this.rootMsg(e));
        }
        JSONObject resource;
        try {
            resource = bodyObj.getJSONObject("resource");
        } catch (Exception e) {
            log.error("微信转账回调处理失败: failType={}", WechatCallbackFailType.PARSE, e);
            return this.failTransfer(req, WechatCallbackFailType.PARSE, "回调 body 的 resource 节点不是对象");
        }
        if (Objects.isNull(resource) || StrUtil.isBlank(resource.getStr("ciphertext"))
                || StrUtil.isBlank(resource.getStr("nonce"))) {
            log.error("微信转账回调处理失败: failType={}, failMsg=缺少 resource.ciphertext / resource.nonce", WechatCallbackFailType.PARSE);
            return this.failTransfer(req, WechatCallbackFailType.PARSE, "缺少 resource.ciphertext / resource.nonce");
        }
        String notifyId = bodyObj.getStr("id");
        String eventType = bodyObj.getStr("event_type");
        // 5. SDK 解析: 验签已通过, 此处失败即 AES-GCM 解密失败(APIv3 密钥不一致)
        try {
            TransferBillsNotifyResult notifyResult = service.getTransferService()
                    .parseTransferBillsNotifyResult(req.getBody(), header);
            // 解密后的业务数据在 getResult() 中
            TransferBillsNotifyResult.DecryptNotifyResult result = notifyResult.getResult();
            return new WechatTransferCallbackParseResp()
                    .setVerified(true)
                    .setOutBillNo(result.getOutBillNo())
                    .setTransferBillNo(result.getTransferBillNo())
                    .setTransferState(result.getState())
                    .setFailReason(result.getFailReason())
                    .setUpdateTime(result.getUpdateTime())
                    .setNotifyId(notifyId)
                    .setEventType(eventType);
        } catch (Exception e) {
            log.error("微信转账回调处理失败: failType={}", WechatCallbackFailType.DECRYPT, e);
            return this.failTransfer(req, WechatCallbackFailType.DECRYPT, this.rootMsg(e));
        }
    }

    /// 解析投诉回调(验签 + 解密)
    ///
    /// 微信支付商户投诉 v2 异步通知, 调用 [WxPayService#parseComplaintNotifyResult]
    /// 完成平台证书验签与 AES 解密。
    /// 分步处理以便区分失败原因: 构建服务 → 构建验签器 → 显式验签 → 报文结构检查 → SDK 解密解析。
    public WechatComplaintCallbackParseResp parseComplaint(WechatCallbackParseReq req) {
        // 1. 构建回调服务: 凭证缺项或私钥格式非法
        WxPayService service;
        try {
            // 回调验签不依赖 appId, 用宽松构建(无需通道应用)
            service = WechatSdkConfig.buildCallbackService(req.getCredential());
        } catch (Exception e) {
            log.error("微信投诉回调处理失败: failType={}", WechatCallbackFailType.CONFIG, e);
            return this.failComplaint(req, WechatCallbackFailType.CONFIG, this.rootMsg(e));
        }
        // 2. 构建验签器: 平台证书下载/APIv3 密钥/支付公钥配置异常均在此步暴露
        Verifier verifier;
        try {
            verifier = service.getConfig().getVerifier();
        } catch (Exception e) {
            log.error("微信投诉回调处理失败: failType={}", WechatCallbackFailType.CREDENTIAL, e);
            return this.failComplaint(req, WechatCallbackFailType.CREDENTIAL, this.rootMsg(e));
        }
        if (Objects.isNull(verifier)) {
            log.error("微信投诉回调处理失败: failType={}, failMsg=未配置平台证书/支付公钥", WechatCallbackFailType.CREDENTIAL);
            return this.failComplaint(req, WechatCallbackFailType.CREDENTIAL, "未配置平台证书/支付公钥");
        }
        // 3. 显式验签(与 SDK 内部算法一致), 区分签名失败与解密失败
        SignatureHeader header = this.buildHeader(req);
        try {
            String signStr = header.getTimeStamp() + "\n" + header.getNonce() + "\n" + req.getBody() + "\n";
            boolean signPassed = verifier.verify(header.getSerial(),
                    signStr.getBytes(StandardCharsets.UTF_8), header.getSignature());
            if (!signPassed) {
                log.error("微信投诉回调处理失败: failType={}, failMsg=签名与平台证书/支付公钥不匹配", WechatCallbackFailType.SIGN);
                return this.failComplaint(req, WechatCallbackFailType.SIGN, "签名与平台证书/支付公钥不匹配");
            }
        } catch (Exception e) {
            log.error("微信投诉回调处理失败: failType={}", WechatCallbackFailType.SIGN, e);
            return this.failComplaint(req, WechatCallbackFailType.SIGN, this.rootMsg(e));
        }
        // 4. 明文报文结构检查(验签通过后、SDK 解析前), 同时提取通知ID与事件类型
        JSONObject bodyObj;
        try {
            bodyObj = JSONUtil.parseObj(req.getBody());
        } catch (Exception e) {
            log.error("微信投诉回调处理失败: failType={}", WechatCallbackFailType.PARSE, e);
            return this.failComplaint(req, WechatCallbackFailType.PARSE, "回调 body 不是合法 JSON: " + this.rootMsg(e));
        }
        JSONObject resource;
        try {
            resource = bodyObj.getJSONObject("resource");
        } catch (Exception e) {
            log.error("微信投诉回调处理失败: failType={}", WechatCallbackFailType.PARSE, e);
            return this.failComplaint(req, WechatCallbackFailType.PARSE, "回调 body 的 resource 节点不是对象");
        }
        if (Objects.isNull(resource) || StrUtil.isBlank(resource.getStr("ciphertext"))
                || StrUtil.isBlank(resource.getStr("nonce"))) {
            log.error("微信投诉回调处理失败: failType={}, failMsg=缺少 resource.ciphertext / resource.nonce", WechatCallbackFailType.PARSE);
            return this.failComplaint(req, WechatCallbackFailType.PARSE, "缺少 resource.ciphertext / resource.nonce");
        }
        String notifyId = bodyObj.getStr("id");
        String eventType = bodyObj.getStr("event_type");
        // 5. SDK 解析: 验签已通过, 此处失败即 AES-GCM 解密失败(APIv3 密钥不一致)
        try {
            ComplaintNotifyResult notifyResult = service.parseComplaintNotifyResult(req.getBody(), header);
            // 解密后的业务数据在 getResult() 中
            ComplaintNotifyResult.DecryptNotifyResult result = notifyResult.getResult();
            return new WechatComplaintCallbackParseResp()
                    .setVerified(true)
                    .setComplaintId(result.getComplaintId())
                    .setActionType(result.getActionType())
                    .setNotifyId(notifyId)
                    .setEventType(eventType);
        } catch (Exception e) {
            log.error("微信投诉回调处理失败: failType={}", WechatCallbackFailType.DECRYPT, e);
            return this.failComplaint(req, WechatCallbackFailType.DECRYPT, this.rootMsg(e));
        }
    }

    /// 构建支付/退款失败响应: 统一回填失败类型、失败原因与明文线索
    private WechatCallbackParseResp fail(WechatCallbackParseReq req, String failType, String failMsg) {
        WechatCallbackParseResp resp = new WechatCallbackParseResp()
                .setVerified(false)
                .setFailType(failType)
                .setFailMsg(this.truncate(failMsg, 200));
        JSONObject bodyObj = this.parseBodyQuietly(req);
        if (Objects.nonNull(bodyObj)) {
            resp.setNotifyId(bodyObj.getStr("id")).setEventType(bodyObj.getStr("event_type"));
        }
        return resp;
    }

    /// 构建转账失败响应: 统一回填失败类型、失败原因与明文线索
    private WechatTransferCallbackParseResp failTransfer(WechatCallbackParseReq req, String failType, String failMsg) {
        WechatTransferCallbackParseResp resp = new WechatTransferCallbackParseResp()
                .setVerified(false)
                .setFailType(failType)
                .setFailMsg(this.truncate(failMsg, 200));
        JSONObject bodyObj = this.parseBodyQuietly(req);
        if (Objects.nonNull(bodyObj)) {
            resp.setNotifyId(bodyObj.getStr("id")).setEventType(bodyObj.getStr("event_type"));
        }
        return resp;
    }

    /// 构建投诉失败响应: 统一回填失败类型、失败原因与明文线索
    private WechatComplaintCallbackParseResp failComplaint(WechatCallbackParseReq req, String failType, String failMsg) {
        WechatComplaintCallbackParseResp resp = new WechatComplaintCallbackParseResp()
                .setVerified(false)
                .setFailType(failType)
                .setFailMsg(this.truncate(failMsg, 200));
        JSONObject bodyObj = this.parseBodyQuietly(req);
        if (Objects.nonNull(bodyObj)) {
            resp.setNotifyId(bodyObj.getStr("id")).setEventType(bodyObj.getStr("event_type"));
        }
        return resp;
    }

    /// 容错解析明文 body, 失败返回 null(失败响应仍可携带已解析出的明文线索)
    private JSONObject parseBodyQuietly(WechatCallbackParseReq req) {
        if (Objects.isNull(req) || StrUtil.isBlank(req.getBody())) {
            return null;
        }
        try {
            return JSONUtil.parseObj(req.getBody());
        } catch (Exception e) {
            return null;
        }
    }

    /// 取最内层非空异常消息(根因), 全链路消息为空时回退最外层异常类名
    private String rootMsg(Throwable e) {
        String msg = null;
        Throwable current = e;
        while (Objects.nonNull(current)) {
            if (StrUtil.isNotBlank(current.getMessage())) {
                msg = current.getMessage();
            }
            if (Objects.equals(current.getCause(), current)) {
                break;
            }
            current = current.getCause();
        }
        return StrUtil.isBlank(msg) ? e.getClass().getSimpleName() : msg;
    }

    /// 按长度截断文案(超长截断, 不追加省略号)
    private String truncate(String text, int maxLength) {
        if (StrUtil.isBlank(text) || text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength);
    }

    /// 构建微信验签头
    private SignatureHeader buildHeader(WechatCallbackParseReq req) {
        return SignatureHeader.builder()
                .serial(req.getSerial())
                .nonce(req.getNonce())
                .signature(req.getSignature())
                .timeStamp(req.getTimestamp())
                .build();
    }
}
