package cc.slokker.itv.media

import platform.Foundation.NSData

/** O [HlsSampleCipher] de uma faixa do HlsReader (Apple), numa chamada só pela ponte. */
class AppleSampleCipher {
    private val cipher = HlsSampleCipher()

    /** O segmento [segment] (com o de inicialização à frente, se mudou) às claras, com a chave [bytes] de [key]. */
    fun process(segment: NSData, key: HlsKey, bytes: NSData): NSData =
        AppleMedia.data(cipher.process(AppleMedia.bytes(segment), AppleMedia.bytes(bytes), key.iv))

    /** Porque é que não se decifra, ou null. */
    fun problem(): String? = cipher.unsupported
}
