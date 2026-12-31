package com.metrowin.metrogram.telegram

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi

/** Downloads, the line of transfers, and what keeps files on the phone: part of [TgStore], in its own file (the state stays in the class). */

internal fun TgStore.register(chatId: Long, m: TgMedia) {
    val (f, name) = when (m) {
        is TgMedia.Photo -> m.full()?.file to "photo"
        is TgMedia.Clip -> m.file to m.name.ifEmpty { "video" }
        is TgMedia.Voice -> m.file to "voice"
        is TgMedia.Audio -> m.file to m.name.ifEmpty { m.title.ifEmpty { "audio" } }
        is TgMedia.Doc -> m.file to m.name.ifEmpty { "file" }
        else -> return
    }
    // Voice, photo, video: downloading is not saving. Only the command of the person ([saveToDevice], or Save in the viewer) puts them outside the app.
    if (f != null) fileInfo[f.id] = TgStore.FileInfo(chatId, name, f.size, keep = m !is TgMedia.Voice && m !is TgMedia.Photo && m !is TgMedia.Clip)
}

/** A file the person asked for is whole: it is copied to the folder of downloads, once. */
internal fun TgStore.maybeKeep(f: TdApi.File) {
    val l = f.local ?: return
    if (!l.isDownloadingCompleted || l.path.isNullOrEmpty()) return
    if (f.id in autosaving) autosaved(f.id, l.path)
    keepWhole(f.id, l.path)
}

internal fun TgStore.keepWhole(id: Int, path: String) {
    val save = saveDownload ?: return
    val info: TgStore.FileInfo?
    synchronized(lock) {
        if (!wanted.remove(id)) return
        val force = forced.remove(id)
        info = fileInfo[id]?.takeIf { (it.keep || force) && !protectedOf(chats[it.chatId]) }
    }
    if (info == null) return
    scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { save(java.io.File(path), info.name) } }
}

/** Starts the download of [fileId] (a tap, or the policy of the user). Only a [manual] one (the button of download) is also copied into the folder of downloads; what is just looked at stays in the private folder of TDLib. The progress comes back as updates of the file. A big file goes through the queue (see [transfers]). */
fun TgStore.download(fileId: Int, priority: Int = 16, manual: Boolean = false) {
    synchronized(lock) { asked.add(fileId); onScreen.remove(fileId); if (manual) wanted.add(fileId) }
    fetch(fileId, priority)
}

/** TDLib counts [fileId] as down but it is not on the disk any more: forgotten and fetched again, once for each run of the app. */
fun TgStore.heal(fileId: Int) {
    if (!synchronized(lock) { healed.add(fileId) }) return
    scope.launch { call(TdApi.DeleteFile(fileId)); download(fileId, 16) }
}

/**
 * A file that something on the screen wants. True when this is what keeps it coming: then [unseen], once it is off the screen, stops it.
 * A file asked for any other way (a tap, the rules of the automatic download, saving) is never stopped by scrolling.
 */
fun TgStore.seen(fileId: Int, priority: Int): Boolean {
    synchronized(lock) {
        onScreen[fileId]?.let { onScreen[fileId] = it + 1; return true }
        val l = files[fileId]?.local
        if (l?.isDownloadingCompleted == true || l?.isDownloadingActive == true) return false
    }
    val mine = synchronized(lock) { (fileId !in asked && fileId !in wanted && fileId !in autosaving && queue.get(fileId) == null).also { if (it) onScreen[fileId] = 1 } }
    fetch(fileId, priority)
    return mine
}

fun TgStore.unseen(fileId: Int) {
    synchronized(lock) {
        val n = onScreen[fileId] ?: return
        if (n > 1) { onScreen[fileId] = n - 1; return }
        onScreen.remove(fileId)
        if (files[fileId]?.local?.isDownloadingCompleted == true || fileId in wanted || fileId in autosaving) return
    }
    cancelDownload(fileId)
}

private fun TgStore.fetch(fileId: Int, priority: Int) {
    val info = synchronized(lock) { fileInfo[fileId] }
    if (info == null || info.size < TgStore.QUEUE_MIN) { startDownload(fileId, priority); return }
    // What a person touched (or a video that plays while it comes) does not wait in the line behind the ones that came by themselves: it starts now, and the line only shows it.
    if (priority >= 32) { synchronized(lock) { queue.startNow(TgTransfer(fileId, info.chatId, info.name, info.size, priority, TgTState.Running)); _transfers.value = queue.list() }; startDownload(fileId, priority); return }
    synchronized(lock) { queue.add(TgTransfer(fileId, info.chatId, info.name, info.size, priority, TgTState.Waiting)); pump() }
}

/** For a video that plays while it comes: how many bytes are down in one piece from [offset] (asks TDLib and waits; for the thread of the player, never the screen). */
fun TgStore.downloadedFrom(fileId: Int, offset: Long): Long = runBlocking { (call(TdApi.GetFileDownloadedPrefixSize(fileId, offset)) as? TdApi.FileDownloadedPrefixSize)?.size ?: 0L }

/** The download of [fileId] goes on from [offset] to the end, first in the line (a jump in a video that plays while it comes). */
fun TgStore.downloadFrom(fileId: Int, offset: Long) { scope.launch { call(TdApi.DownloadFile(fileId, 32, offset, 0, false)) } }

/** Downloads [fileId] again and waits for it: the path of the whole file, or null. For a file that TDLib counts as down but is gone from the disk. */
suspend fun TgStore.fetchWhole(fileId: Int): String? {
    val r = call(TdApi.DownloadFile(fileId, 32, 0, 0, true))
    if (r !is TdApi.File) { synchronized(lock) { fail(r) }; return null }
    synchronized(lock) { files[r.id] = r; forgetFile(r.id); if (openId != 0L) publishConv(NONE) }
    return r.local?.takeIf { it.isDownloadingCompleted }?.path?.takeIf { it.isNotEmpty() }
}

internal fun TgStore.startDownload(fileId: Int, priority: Int) {
    scope.launch {
        val r = call(TdApi.DownloadFile(fileId, priority, 0, 0, false))
        synchronized(lock) {
            if (r is TdApi.File) { files[r.id] = r; forgetFile(r.id); maybeKeep(r); if (r.id in faceIds) faceMoved(); if (r.local?.isDownloadingCompleted != true) moving.add(r.id); settle(r); if (openId != 0L) publishConv(NONE) } else if (fail(r)) { moving.remove(fileId); queue.fail(fileId); pump() }
        }
    }
}

/** Starts what the queue lets start now. Called with the lock held. */
internal fun TgStore.pump() {
    queue.next(net() == TgNet.Wifi && charging()).forEach { startDownload(it.fileId, it.priority) }
    _transfers.value = queue.list()
}

/** Looks again at what may start (the phone may have been plugged in or joined a Wi-Fi). The screen calls it every half minute. */
fun TgStore.tick() { synchronized(lock) { retryFailed(); pump() } }

/** A download that stopped by itself (a network that went away) is put in the line again at the next look, up to [TgStore.MAX_TRIES] times each. Called with the lock held. */
internal fun TgStore.retryFailed() {
    queue.list().filter { it.state == TgTState.Failed && (tries[it.fileId] ?: 0) < TgStore.MAX_TRIES }.forEach { tries[it.fileId] = (tries[it.fileId] ?: 0) + 1; queue.resume(it.fileId) }
}

fun TgStore.pauseTransfer(fileId: Int) {
    synchronized(lock) { queue.pause(fileId); pump() }
    scope.launch { call(TdApi.CancelDownloadFile(fileId, false)) }
}

fun TgStore.resumeTransfer(fileId: Int) { synchronized(lock) { queue.resume(fileId); pump() } }

/** Moves a download up or down the line ([delta] is added to its priority; a running one is told to TDLib again). */
fun TgStore.bumpTransfer(fileId: Int, delta: Int) {
    synchronized(lock) {
        queue.bump(fileId, delta)
        val t = queue.get(fileId)
        if (t?.state == TgTState.Running) startDownload(fileId, t.priority)
        pump()
    }
}

fun TgStore.cancelDownload(fileId: Int) {
    synchronized(lock) { queue.remove(fileId); asked.remove(fileId); onScreen.remove(fileId); wanted.remove(fileId); forced.remove(fileId); moving.remove(fileId); pump() }
    scope.launch { call(TdApi.CancelDownloadFile(fileId, false)) }
}

internal fun TgStore.fileDone(f: TdApi.File) {
    val l = f.local ?: return
    queue.get(f.id) ?: return
    queue.progress(f.id, l.downloadedSize)
    settle(f)
}

/** A running download that TDLib says is whole, or has stopped without being whole, leaves its slot of the line; else the slots fill up and no video comes by itself any more. Called with the lock held. */
internal fun TgStore.settle(f: TdApi.File) {
    val l = f.local ?: return
    val state = queue.get(f.id)?.state
    when {
        // A download written off as stopped that went on and ended is done after all.
        l.isDownloadingCompleted && (state == TgTState.Running || state == TgTState.Failed) -> { moving.remove(f.id); tries.remove(f.id); queue.finish(f.id); pump() }
        state != TgTState.Running -> _transfers.value = queue.list()
        l.isDownloadingActive -> { moving.add(f.id); _transfers.value = queue.list() }
        moving.remove(f.id) -> { queue.fail(f.id); pump() }
        else -> _transfers.value = queue.list()
    }
}

/** A file that is moving updates many times a second; the chat is drawn again for it at most every 150 ms, and always when the transfer starts or ends. */
internal fun TgStore.progressWorthDrawing(f: TdApi.File): Boolean {
    val moving = f.local?.isDownloadingActive == true || f.remote?.isUploadingActive == true
    if (!moving) return true
    val t = now()
    if (t - progressAt < 150) return false
    progressAt = t
    return true
}

/** Adds to the counter of a chat what a file moved since the last update (down and up), by the network of the moment. The counter is written every ten seconds, not at each update. */
internal fun TgStore.countFile(f: TdApi.File) {
    val chat = fileInfo[f.id]?.chatId ?: return
    val down = f.local?.downloadedSize ?: 0
    val up = f.remote?.uploadedSize ?: 0
    val dd = (down - (seenDown[f.id] ?: 0)).coerceAtLeast(0)
    val du = (up - (seenUp[f.id] ?: 0)).coerceAtLeast(0)
    seenDown[f.id] = down; seenUp[f.id] = up
    if (dd == 0L && du == 0L) return
    val n = net().ordinal
    pendingUsage.getOrPut(chat) { LongArray(6) }.also { it[n] += dd; it[3 + n] += du }
    if (now() - usageFlushed > 10_000) flushUsageLocked()
}

internal fun TgStore.flushUsageLocked() {
    usageFlushed = now()
    val todo = pendingUsage.toMap()
    pendingUsage.clear()
    todo.forEach { (chat, v) -> (0..2).forEach { n -> if (v[n] != 0L || v[3 + n] != 0L) box.addUsage(chat, TgNet.entries[n], v[n], v[3 + n]) } }
}

/** Writes the data counter now (the screen leaves, or a page wants to show it). */
fun TgStore.flushUsage() { synchronized(lock) { flushUsageLocked() } }

/** Automatic download is on here and now, and this file is over its limit: the bubble says why it did not come by itself. */
internal fun TgStore.overAutoLimit(media: TgMedia, size: Long): Boolean {
    val kind = synchronized(lock) { chats[openId]?.let(::kindOf) } ?: TgChatKind.Private
    val limit = autoLimitFor(box.data.value, autoFor(synchronized(lock) { openId }), net(), chatClassOf(kind), media)
    return limit in 1 until size
}

/** What may come down by itself in [chatId]: the choice of a group when it has one. */
internal fun TgStore.autoFor(chatId: Long): TgAuto = local.groupPref(chatId).auto.let { if (it in 1..TgAuto.entries.size) TgAuto.entries[it - 1] else auto() }

/** The files of [media] the rules let come down by themselves in the chat that is open. */
internal fun TgStore.autoHere(media: TgMedia): List<TgFile> {
    if (autoBlocked()) return emptyList()
    val kind = synchronized(lock) { chats[openId]?.let(::kindOf) } ?: TgChatKind.Private
    return autoFilesFor(media, autoLimitFor(box.data.value, autoFor(synchronized(lock) { openId }), net(), chatClassOf(kind), media))
}

/** A message that came in: the files the rules of the user let come down without a tap (of our own only the photos, never a one view picture). */
internal fun TgStore.autoFetch(m: TdApi.Message) {
    val media = mediaOf(m.content, ::latest) ?: return
    if (oneViewOf(m.content)) return
    // The still of a video comes down whatever the rules: it is tiny, and without it nothing tells what the video is.
    (media as? TgMedia.Clip)?.thumb?.file?.takeIf { !it.done && !it.loading }?.let { download(it.id, 8) }
    // Our own photo too: sent from another device, or its copy gone, it would stay a blur. Other kinds wait for a tap.
    if (m.isOutgoing && media !is TgMedia.Photo) return
    val c = chats[m.chatId]
    val kind = c?.let(::kindOf) ?: TgChatKind.Private
    val data = box.data.value
    val blocked = autoBlocked()
    val limit = if (blocked) 0L else autoLimitFor(data, autoFor(m.chatId), net(), chatClassOf(kind), media)
    register(m.chatId, media)
    autoFilesFor(media, limit).forEach { download(it.id, 1, manual = false) }
    if (!m.isOutgoing) autosaveOf(m, media, kind)
    // A favorite chat with the smart download on: big files wait in the queue and start when the phone is on Wi-Fi and charging.
    if (!blocked && data.smart && m.chatId in data.favorites && (media is TgMedia.Clip || media is TgMedia.Doc || media is TgMedia.Audio)) {
        val f = when (media) { is TgMedia.Clip -> media.file; is TgMedia.Doc -> media.file; is TgMedia.Audio -> media.file }
        if (!f.done && !f.loading && f.size in 1..TgStore.SMART_MAX) {
            register(m.chatId, media)
            queue.add(TgTransfer(f.id, m.chatId, fileInfo[f.id]?.name.orEmpty(), f.size, 1, TgTState.Waiting, smart = true))
            pump()
        }
    }
}

/** The rule of the account for this chat: the exception of the chat, else the one of its kind. */
internal fun TgStore.autosaveRule(chatId: Long, kind: TgChatKind): TdApi.ScopeAutosaveSettings? {
    val a = autosave ?: return null
    return a.exceptions.orEmpty().firstOrNull { it.chatId == chatId }?.settings ?: when (kind) { TgChatKind.Group -> a.groupSettings; TgChatKind.Channel -> a.channelSettings; else -> a.privateChatSettings }
}

/** A picture or video that came in and the account wants in the gallery: its big file comes down (a video only up to the size chosen) and is written when whole. */
internal fun TgStore.autosaveOf(m: TdApi.Message, media: TgMedia, kind: TgChatKind) {
    val rule = autosaveRule(m.chatId, kind) ?: return
    if (protectedOf(chats[m.chatId])) return
    val (f, video) = when {
        media is TgMedia.Photo && rule.autosavePhotos -> media.full()?.file to false
        media is TgMedia.Clip && rule.autosaveVideos && media.kind == ClipKind.Video && (rule.maxVideoFileSize <= 0 || media.file.size <= rule.maxVideoFileSize) -> media.file to true
        else -> return
    }
    if (f == null) return
    autosaving[f.id] = video
    if (f.done && f.path != null) autosaved(f.id, f.path) else if (!f.loading) download(f.id, 1, manual = false)
}

internal fun TgStore.autosaved(id: Int, path: String) {
    val video = autosaving.remove(id) ?: return
    val save = saveGallery ?: return
    val name = fileInfo[id]?.name ?: if (video) "video" else "photo"
    scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { save(java.io.File(path), name, video) } }
}
