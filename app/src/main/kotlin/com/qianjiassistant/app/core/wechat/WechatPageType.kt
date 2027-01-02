package com.qianjiassistant.app.core.wechat

enum class WechatPageType {
    WechatPersonalRedPacketSend,
    WechatGroupRedPacketDetail,
    WechatPersonalRedPacketReceive,
    WechatPersonalRedPacketReceive2,
    WeChatTransferDetail,
    WeChatTransferInDetail,
    WeChatBillDetail,
    WeChatTransferDetailWaiting,
    WechatWithdrawSuccess,
    WechatWithdrawDetail,
    WechatChargeDetail,
    WechatPayPassword,
    WeChatPaySuccess,
    UNKNOWN,
}

class WechatLauncherGate {
    @Volatile
    var lastClassName: String = ""
        private set

    fun onWindowStateChanged(eventPkg: String, className: String) {
        if (eventPkg != "com.tencent.mm") return
        lastClassName = className
    }

    fun reset() {
        lastClassName = ""
    }
}
