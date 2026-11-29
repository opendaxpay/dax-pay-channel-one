package cn.daxpay.open.channel.wechat.config;

import cn.hutool.core.util.StrUtil;
import com.github.binarywang.wxpay.config.WxPayConfig;
import com.github.binarywang.wxpay.service.WxPayService;
import com.github.binarywang.wxpay.service.impl.WxPayServiceImpl;
import cn.daxpay.open.platform.core.exception.ChannelErrorCode;
import cn.daxpay.open.platform.core.exception.ChannelServiceException;
import cn.daxpay.open.platform.core.util.RsaKeyLoader;

import java.security.spec.InvalidKeySpecException;

/// # 微信 SDK 客户端构建工具
///
/// 根据主应用下发的通道凭证 [WechatSdkCredential] 构建 WxJava [WxPayService], 支持两种验签模式:
///
/// ## 验签模式(WxJava 4.8.6.B 默认全公钥模式 fullPublicKeyModel=true)
/// - **支付公钥新模式**: 凭证配置了 publicKeyId + publicKey 时启用, 免平台证书自动轮换(微信官方推荐)
/// - publicKeyId 为空时 SDK 直接抛错(不再自动下载平台证书), 凭证必须配齐公钥两件套
public class WechatSdkConfig {

    /// 根据通道凭证构建 [WxPayService]
    ///
    /// 必填字段: wxMchId / wxAppId / apiKeyV3 / privateKey / certSerialNo。
    /// 支付公钥模式 publicKeyId 非空时自动启用。
    public static WxPayService buildService(WechatSdkCredential credential) {
        // 必填校验(下单签名路径, appId 必填)
        if (StrUtil.hasBlank(credential.getWxMchId(), credential.getWxAppId(),
                credential.getApiKeyV3(), credential.getPrivateKey(), credential.getCertSerialNo())) {
            // 微信: 通道配置无效
            throw new ChannelServiceException(ChannelErrorCode.INVALID_CONFIG,
                    "channel.error.wechatInvalidConfig");
        }
        WxPayService service = new WxPayServiceImpl();
        service.setConfig(toConfig(credential));
        return service;
    }

    /// 回调验签专用构建: 不要求 appId
    ///
    /// 回调验签+解密仅需 apiKeyV3 与证书(平台证书模式还需 mchId 做证书自动下载鉴权),
    /// 不依赖 wxAppId; appId 为空时 WxJava 解析回调不受影响。
    public static WxPayService buildCallbackService(WechatSdkCredential credential) {
        // 回调必填: apiKeyV3 + 证书 + mchId(平台证书模式证书下载鉴权)
        if (StrUtil.hasBlank(credential.getWxMchId(), credential.getApiKeyV3(),
                credential.getPrivateKey(), credential.getCertSerialNo())) {
            // 微信: 通道配置无效
            throw new ChannelServiceException(ChannelErrorCode.INVALID_CONFIG,
                    "channel.error.wechatInvalidConfig");
        }
        WxPayService service = new WxPayServiceImpl();
        service.setConfig(toConfig(credential));
        return service;
    }

    /// 投诉专用构建: 不要求 appId
    ///
    /// 投诉是主动 API 调用(列表/回复/完结/传图/下图), 签名仅需商户号 + 证书, 请求不读 appId;
    /// 主应用投诉凭证按"不解析应用"口径组装, wxAppId 恒为空, 故不能用 [#buildService] 的必填校验。
    public static WxPayService buildComplaintService(WechatSdkCredential credential) {
        // 投诉必填: mchId + apiKeyV3 + 证书(不含 appId)
        if (StrUtil.hasBlank(credential.getWxMchId(), credential.getApiKeyV3(),
                credential.getPrivateKey(), credential.getCertSerialNo())) {
            // 微信: 通道配置无效
            throw new ChannelServiceException(ChannelErrorCode.INVALID_CONFIG,
                    "channel.error.wechatInvalidConfig");
        }
        WxPayService service = new WxPayServiceImpl();
        service.setConfig(toConfig(credential));
        return service;
    }

    /// 凭证 → WxPayConfig(appId 为空时仅影响下单签名, 不影响回调验签)
    private static WxPayConfig toConfig(WechatSdkCredential credential) {
        WxPayConfig config = new WxPayConfig();
        config.setAppId(credential.getWxAppId());
        config.setMchId(credential.getWxMchId());
        config.setApiV3Key(credential.getApiKeyV3());
        // 商户私钥(WxJava 只认 PKCS#8, 归一化兼容 PKCS#1 与 PEM 头尾)
        config.setPrivateKeyString(normalizePrivateKey(credential.getPrivateKey()));
        // 商户证书序列号
        config.setCertSerialNo(credential.getCertSerialNo());

        // 支付公钥新模式(优先): 配置了 publicKeyId 则启用, 免平台证书轮换
        if (StrUtil.isNotBlank(credential.getPublicKeyId())) {
            config.setPublicKeyId(credential.getPublicKeyId());
            // 支付公钥归一化为 X.509(兼容商户粘贴的 PKCS#1 与 PEM 头尾)
            config.setPublicKeyString(normalizePublicKey(credential.getPublicKey()));
        }

        // API域名(非空时覆盖, 留空走官方 api.mch.weixin.qq.com; 联调演练指向模拟网关, WxJava 自动加入 trustedHosts)
        if (StrUtil.isNotBlank(credential.getApiHostUrl())) {
            config.setApiHostUrl(credential.getApiHostUrl());
        }

        // 服务商模式: 将特约商户信息(sub_mchid/sub_appid)注入 WxPayConfig
        if (StrUtil.isNotBlank(credential.getSubMchId())) {
            config.setSubMchId(credential.getSubMchId());
            if (StrUtil.isNotBlank(credential.getSubAppId())) {
                config.setSubAppId(credential.getSubAppId());
            }
        }
        return config;
    }

    /// 归一化商户私钥为 PKCS#8 裸 Base64(WxJava 只认标准格式, 于此兼容 PKCS#1 与 PEM 头尾)
    private static String normalizePrivateKey(String key) {
        try {
            return RsaKeyLoader.toPkcs8Base64(key);
        } catch (InvalidKeySpecException e) {
            // 微信: 通道配置无效
            throw new ChannelServiceException(ChannelErrorCode.INVALID_CONFIG,
                    "channel.error.wechatInvalidConfig");
        }
    }

    /// 归一化微信支付公钥为 X.509 裸 Base64(兼容 PKCS#1 与 PEM 头尾; 留空时保持原值, 避免把签名链路一起阻断)
    private static String normalizePublicKey(String key) {
        if (StrUtil.isBlank(key)) {
            return key;
        }
        try {
            return RsaKeyLoader.toX509Base64(key);
        } catch (InvalidKeySpecException e) {
            // 微信: 通道配置无效
            throw new ChannelServiceException(ChannelErrorCode.INVALID_CONFIG,
                    "channel.error.wechatInvalidConfig");
        }
    }
}
