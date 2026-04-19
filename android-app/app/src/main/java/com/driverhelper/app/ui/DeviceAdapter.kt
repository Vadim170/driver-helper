package com.driverhelper.app.ui

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.driverhelper.app.data.DiscoveredDial
import com.driverhelper.app.databinding.ItemDeviceBinding

class DeviceAdapter(
    private val onClick: (DiscoveredDial) -> Unit,
) : ListAdapter<DiscoveredDial, DeviceAdapter.DeviceViewHolder>(DiffCallback) {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeviceViewHolder {
        return DeviceViewHolder(
            ItemDeviceBinding.inflate(LayoutInflater.from(parent.context), parent, false),
            onClick,
        )
    }

    override fun onBindViewHolder(holder: DeviceViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class DeviceViewHolder(
        private val binding: ItemDeviceBinding,
        private val onClick: (DiscoveredDial) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(device: DiscoveredDial) {
            binding.deviceNameText.text = buildString {
                append(device.name)
                if (device.isPreferred) {
                    append("  [saved]")
                }
                if (device.isBonded) {
                    append("  [bonded]")
                }
            }
            binding.deviceAddressText.text = "${device.address} • RSSI ${device.rssi}"
            binding.deviceNameText.setTypeface(null, if (device.isPreferred) Typeface.BOLD else Typeface.NORMAL)
            binding.root.setOnClickListener { onClick(device) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<DiscoveredDial>() {
        override fun areItemsTheSame(oldItem: DiscoveredDial, newItem: DiscoveredDial): Boolean {
            return oldItem.address == newItem.address
        }

        override fun areContentsTheSame(oldItem: DiscoveredDial, newItem: DiscoveredDial): Boolean {
            return oldItem == newItem
        }
    }
}
