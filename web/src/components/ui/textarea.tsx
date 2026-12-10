import * as React from "react"
import { cn } from "cn"

function Textarea({ className, ...props }: React.ComponentProps<"textarea">) {
  return (
    <textarea
      data-slot="textarea"
      className={cn(
        "field-input min-h-20 resize-y",
        className
      )}
      {...props}
    />
  )
}

export { Textarea }
