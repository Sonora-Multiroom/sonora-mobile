package sonora.multiroom.mobile.ui.session

/** Records what would reach Android; [accepts] false stands for a refused publish. */
class FakeShareTargetPublisher(override var maxCount: Int = 15) : ShareTargetPublisher {
    var accepts = true
    val published = mutableListOf<List<PublishedShareTarget>>()
    var clears = 0
    val used = mutableListOf<String>()

    override fun publish(targets: List<PublishedShareTarget>): Boolean {
        published += targets
        return accepts
    }

    override fun clear() {
        clears++
    }

    override fun reportUsed(id: String) {
        used += id
    }
}
