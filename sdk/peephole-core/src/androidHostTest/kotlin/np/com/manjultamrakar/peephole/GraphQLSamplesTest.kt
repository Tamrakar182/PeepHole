package np.com.manjultamrakar.peephole

import np.com.manjultamrakar.peephole.capture.GraphQLDetector
import np.com.manjultamrakar.peephole.protocol.GraphQLInfo
import np.com.manjultamrakar.peephole.protocol.GraphQLOperationType
import np.com.manjultamrakar.peephole.protocol.Header
import np.com.manjultamrakar.peephole.protocol.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class GraphQLSamplesTest {
    @Test
    fun detectsTheSharedSamples() {
        for (sample in (Json.parse(File("../../protocol/samples/graphql.json").readText()) as List<*>).map { it as Map<*, *> }) {
            val headers = (sample["headers"] as? List<*>).orEmpty().map { it as List<*> }.map { Header(it[0] as String, it[1] as String) }
            val expected = (sample["graphql"] as Map<*, *>?)?.let {
                GraphQLInfo(
                    it["operationName"] as String?, GraphQLOperationType.valueOf(it["operationType"] as String), it["query"] as String?,
                    it["variables"] as String?, it["persisted"] == true,
                )
            }
            val found = GraphQLDetector.detect(sample["method"] as String, sample["url"] as String, headers, sample["contentType"] as String?, sample["body"] as String?)
            assertEquals(expected, found, sample["about"] as String)
        }
    }
}
