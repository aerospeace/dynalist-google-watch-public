package com.example.dynalistwatch.wear.data

class FakeDynalistApi : DynalistApi {
    var reads = 0
    var inserts = 0
    var deletes = 0
    var failDelete = false
    var onRead: suspend () -> InboxResponse = { document() }
    var onInsert: suspend () -> Unit = {}

    override suspend fun getInbox(url: String, authorization: String): InboxResponse {
        reads++
        return onRead()
    }

    override suspend fun editDocument(
        url: String,
        authorization: String,
        request: EditDocumentRequest
    ): EditDocumentResponse {
        if (request.changes.single().action == "delete") {
            deletes++
            return EditDocumentResponse(changeCount = if (failDelete) 0 else 1)
        }
        inserts++
        onInsert()
        return EditDocumentResponse(changeCount = 1)
    }

    override suspend fun addInboxItem(
        url: String,
        authorization: String,
        request: AddInboxItemRequest
    ): AddInboxItemResponse {
        inserts++
        onInsert()
        return AddInboxItemResponse(nodeId = "new")
    }

    companion object {
        fun document() = InboxResponse(
            "file",
            "root",
            ApiNode(
                "root",
                content = "Inbox",
                children = listOf(
                    ApiNode(
                        "folder",
                        content = "Folder",
                        children = listOf(ApiNode("child", content = "Nested task"))
                    ),
                    ApiNode("leaf", content = "Task")
                )
            )
        )
    }
}
