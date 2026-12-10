package ru.wildberries.pub.splitter.impl.data

import java.io.IOException

internal class SplitterHttpException(val code: Int) : IOException("HTTP $code")
