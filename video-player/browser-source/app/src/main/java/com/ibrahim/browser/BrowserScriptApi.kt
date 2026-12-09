package com.ibrahim.browser

import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.Function
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject

class BrowserScriptApi(private val host: Host) {
    interface Host {
        fun addToolbarButton(id: String, title: String, actionName: String)
        fun showMessage(message: String)
        fun clearScriptToolbar()
    }

    private val actions = linkedMapOf<String, Function>()

    fun reset() {
        actions.clear()
        host.clearScriptToolbar()
    }

    fun attach(cx: Context, scope: Scriptable) {
        val browser = cx.newObject(scope)
        ScriptableObject.putProperty(browser, "registerToolbarButton", object : BaseFunction() {
            override fun call(cx: Context, scope: Scriptable, thisObj: Scriptable, args: Array<out Any>): Any {
                val id = args.getOrNull(0)?.toString().orEmpty()
                val title = args.getOrNull(1)?.toString().orEmpty()
                val callback = args.getOrNull(2) as? Function
                if (callback != null) registerToolbarButton(id, title, callback)
                return Context.getUndefinedValue()
            }
        })
        ScriptableObject.putProperty(browser, "toast", object : BaseFunction() {
            override fun call(cx: Context, scope: Scriptable, thisObj: Scriptable, args: Array<out Any>): Any {
                toast(args.getOrNull(0)?.toString().orEmpty())
                return Context.getUndefinedValue()
            }
        })
        ScriptableObject.putProperty(scope, "browser", browser)
    }

    private fun registerToolbarButton(id: String, title: String, callback: Function) {
        val safeId = id.trim().take(48)
        if (safeId.isEmpty()) return
        val actionName = "script:$safeId"
        actions[actionName] = callback
        host.addToolbarButton(safeId, title.take(24), actionName)
    }

    private fun toast(message: String) = host.showMessage(message.take(240))

    fun invokeAction(name: String) {
        val callback = actions[name] ?: return
        val cx = Context.enter()
        try {
            callback.call(cx, callback.parentScope, callback.parentScope, emptyArray())
        } catch (error: Exception) {
            host.showMessage("خطأ في السكربت: " + (error.message ?: "غير معروف"))
        } finally { Context.exit() }
    }
}
