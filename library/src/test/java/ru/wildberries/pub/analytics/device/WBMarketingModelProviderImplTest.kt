package ru.wildberries.pub.analytics.device

import io.kotest.core.spec.style.BehaviorSpec
import io.mockk.verify
import kotlin.test.assertEquals
import ru.wildberries.pub.analytics.utils.mockLogger

@Suppress("unused")
internal class WBMarketingModelProviderImplTest : BehaviorSpec({

    Given("Marketing model provider is created") {

        When("marketingModel is accessed") {
            val provider = WBMarketingModelProviderImpl(mockLogger())
            val model = provider.marketingModel

            Then("It resolves the model") {
                assertEquals("", model)
            }
        }

        When("marketingModel is accessed multiple times") {
            val log = mockLogger()
            val provider = WBMarketingModelProviderImpl(log)
            repeat(3) { provider.marketingModel }

            Then("It is resolved only once") {
                verify(exactly = 1) { log.logException(any()) }
            }
        }
    }
})
