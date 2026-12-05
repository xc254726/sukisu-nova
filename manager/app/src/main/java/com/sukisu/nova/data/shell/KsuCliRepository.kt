package com.sukisu.nova.data.shell

import com.topjohnwu.superuser.Shell
import com.sukisu.nova.ui.util.createRootShell
import com.sukisu.nova.ui.util.getRootShell as utilGetRootShell
import com.sukisu.nova.ui.util.rootAvailable as utilRootAvailable

/**
 * 移植自 BakaSU 的精简 shell 仓库：文件管理 / 监听界面只需要 root shell 入口，
 * 其余能力直接复用 com.sukisu.nova.ui.util 的顶层 shell 函数。
 */
class KsuCliRepository {
    fun getRootShell(globalMnt: Boolean = false): Shell = utilGetRootShell(globalMnt)

    /** 新建一条独立的 root shell（调用方负责 close）。适合一次性/周期性探测，避免排队堵死共享 shell。 */
    fun newRootShell(globalMnt: Boolean = false): Shell = createRootShell(globalMnt)

    fun rootAvailable(): Boolean = utilRootAvailable()
}
