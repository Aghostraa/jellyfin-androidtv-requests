package org.jellyfin.androidtv.ui.composable

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class TypeOnOkTests : FunSpec({
	test("D-pad keys on a field that is not typing pass through to focus search") {
		listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight).forEach { key ->
			typeOnOkKey(typing = false, key = key, type = KeyEventType.KeyDown) shouldBe TypeOnOkKey.Pass
		}
	}

	test("OK starts typing when it is released, and its press is eaten so nothing is typed") {
		typeOnOkKey(typing = false, key = Key.DirectionCenter, type = KeyEventType.KeyDown) shouldBe TypeOnOkKey.Consume
		typeOnOkKey(typing = false, key = Key.DirectionCenter, type = KeyEventType.KeyUp) shouldBe TypeOnOkKey.StartTyping
		typeOnOkKey(typing = false, key = Key.Enter, type = KeyEventType.KeyUp) shouldBe TypeOnOkKey.StartTyping
	}

	test("while typing, every key goes to the field") {
		typeOnOkKey(typing = true, key = Key.DirectionCenter, type = KeyEventType.KeyUp) shouldBe TypeOnOkKey.Pass
		typeOnOkKey(typing = true, key = Key.A, type = KeyEventType.KeyDown) shouldBe TypeOnOkKey.Pass
	}
})
