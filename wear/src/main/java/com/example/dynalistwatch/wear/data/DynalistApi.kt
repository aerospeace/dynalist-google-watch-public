package com.example.dynalistwatch.wear.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Url

interface DynalistApi {
    @GET
    suspend fun getInbox(
        @Url url: String,
        @Header("Authorization") authorization: String
    ): InboxResponse

    @POST
    suspend fun editDocument(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Body request: EditDocumentRequest
    ): EditDocumentResponse

    @POST
    suspend fun addInboxItem(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Body request: AddInboxItemRequest
    ): AddInboxItemResponse
}

@Serializable
data class ApiNode(
    val id: String,
    @SerialName("document_id") val documentId: String? = null,
    @SerialName("parent_id") val parentId: String? = null,
    val content: String = "",
    val heading: Int = 0,
    val color: Int = 0,
    val children: List<ApiNode> = emptyList()
)

@Serializable
data class InboxResponse(
    @SerialName("document_id") val documentId: String,
    @SerialName("node_id") val nodeId: String,
    val node: ApiNode
)

@Serializable
data class EditDocumentRequest(val changes: List<NodeChange>)

@Serializable
data class NodeChange(
    val action: String,
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("node_id") val nodeId: String? = null,
    val index: Int? = null,
    val content: String? = null
)

@Serializable
data class EditDocumentResponse(
    @SerialName("document_id") val documentId: String = "",
    @SerialName("change_count") val changeCount: Int = 0
)

@Serializable
data class AddInboxItemRequest(val content: String, val index: Int = 0)

@Serializable
data class AddInboxItemResponse(
    @SerialName("document_id") val documentId: String = "",
    @SerialName("node_id") val nodeId: String = ""
)

@Serializable
data class DynalistNode(
    val id: String,
    val content: String = "",
    val heading: Int = 0,
    val color: Int = 0,
    val children: List<String> = emptyList()
)
