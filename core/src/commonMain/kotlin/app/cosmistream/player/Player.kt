package app.cosmistream.player
interface Player { fun open(uri:String); fun play(); fun pause(); fun seekTo(ms:Long); fun stop() }
