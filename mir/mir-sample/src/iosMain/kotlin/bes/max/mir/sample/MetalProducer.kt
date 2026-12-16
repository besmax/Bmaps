/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package bes.max.mir.sample

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGSizeMake
import platform.Metal.MTLClearColorMake
import platform.Metal.MTLCommandBufferProtocol
import platform.Metal.MTLCreateSystemDefaultDevice
import platform.Metal.MTLDrawableProtocol
import platform.Metal.MTLLoadActionClear
import platform.Metal.MTLOriginMake
import platform.Metal.MTLPixelFormatBGRA8Unorm
import platform.Metal.MTLRenderPassDescriptor
import platform.Metal.MTLResourceStorageModeShared
import platform.Metal.MTLSizeMake
import platform.Metal.MTLStoreActionStore
import platform.Metal.MTLTextureProtocol
import platform.QuartzCore.CAMetalLayer

internal class MetalProducer {
    private val device = checkNotNull(MTLCreateSystemDefaultDevice())
    private val queue = checkNotNull(device.newCommandQueue())
    val layer = CAMetalLayer().apply {
        device = this@MetalProducer.device as objcnames.protocols.MTLDeviceProtocol
        pixelFormat = MTLPixelFormatBGRA8Unorm
        framebufferOnly = false
    }

    fun draw(frame: MetalFrame): Boolean = autoreleasepool {
        layer.presentsWithTransaction = frame.presentsWithTransaction
        val width = frame.width.toDouble()
        val height = frame.height.toDouble()
        if (layer.drawableSize.useContents { this.width != width || this.height != height }) {
            layer.drawableSize = CGSizeMake(width, height)
        }

        val command = queue.commandBuffer() ?: return@autoreleasepool false
        val drawable = layer.nextDrawable() ?: return@autoreleasepool false
        val texture = drawable.texture() as MTLTextureProtocol
        if (!command.clear(texture, frame.background)) return@autoreleasepool false
        val patch = frame.patch()
        if (patch != null && !command.copy(texture, patch)) return@autoreleasepool false
        command.submit(drawable as MTLDrawableProtocol, frame)
        true
    }

    private fun MTLCommandBufferProtocol.clear(texture: MTLTextureProtocol, color: Int): Boolean {
        fun channel(shift: Int) = ((color ushr shift) and 255) / 255.0
        val pass = MTLRenderPassDescriptor()
        pass.colorAttachments.objectAtIndexedSubscript(0uL).apply {
            this.texture = texture
            loadAction = MTLLoadActionClear
            storeAction = MTLStoreActionStore
            clearColor = MTLClearColorMake(channel(16), channel(8), channel(0), 1.0)
        }
        val encoder = renderCommandEncoderWithDescriptor(pass) ?: return false
        encoder.endEncoding()
        return true
    }

    private fun MTLCommandBufferProtocol.copy(texture: MTLTextureProtocol, patch: MetalPatch): Boolean {
        val bytesPerRow = (patch.stride * Int.SIZE_BYTES).toULong()
        val length = bytesPerRow * patch.height.toULong()
        val buffer = patch.pixels.usePinned {
            this@MetalProducer.device.newBufferWithBytes(it.addressOf(0), length, MTLResourceStorageModeShared)
        } ?: return false
        val encoder = blitCommandEncoder() ?: return false
        encoder.copyFromBuffer(
            sourceBuffer = buffer,
            sourceOffset = 0uL,
            sourceBytesPerRow = bytesPerRow,
            sourceBytesPerImage = length,
            sourceSize = MTLSizeMake(patch.width.toULong(), patch.height.toULong(), 1uL),
            toTexture = texture,
            destinationSlice = 0uL,
            destinationLevel = 0uL,
            destinationOrigin = MTLOriginMake(patch.left.toULong(), patch.top.toULong(), 0uL),
        )
        encoder.endEncoding()
        return true
    }
}

private fun MTLCommandBufferProtocol.submit(drawable: MTLDrawableProtocol, frame: MetalFrame) {
    recordPresentation(drawable, frame)
    if (frame.presentsWithTransaction) {
        // Present on the main thread while the host's Core Animation transaction is open.
        commit()
        waitUntilScheduled()
        drawable.present()
    } else {
        presentDrawable(drawable)
        commit()
    }
}

internal expect fun recordPresentation(drawable: MTLDrawableProtocol, frame: MetalFrame)
