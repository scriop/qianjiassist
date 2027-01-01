package com.qianjiassistant.app.service

object SimGate {
    @Volatile
    var virtualPackage: String? = null

    @Volatile
    var qianjiSimActive: Boolean = false
}
