package com.exkor.kittyaddon.init.types

import com.exkor.kittyaddon.commands.CommandBuilder

interface ICommandProvider {
    fun CommandBuilder.command()
}