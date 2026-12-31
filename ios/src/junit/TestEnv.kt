// The Env of it/LiveServersIT.kt, taken out of a file whose tests want real servers.
package com.xlollx.songport.it

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.platform.Env

class TestEnv(private val e: ContractEnv = ContractEnv()) : Env by e {
    override val redirectUri = ""
}
