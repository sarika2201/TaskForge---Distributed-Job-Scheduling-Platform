package com.taskforge.controlplane.security;

import com.taskforge.controlplane.entity.User;
import com.taskforge.controlplane.repository.UserRepository;
import java.util.Locale;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/** Spring Security account lookup backed by the persisted user table. */
@Service
public class TaskForgeUserDetailsService implements UserDetailsService {
    private final UserRepository users;

    public TaskForgeUserDetailsService(UserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String usernameOrEmail) throws UsernameNotFoundException {
        String identifier = usernameOrEmail.trim().toLowerCase(Locale.ROOT);
        User user = (identifier.contains("@") ? users.findByEmail(identifier) : users.findByUsername(identifier))
                .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
        return org.springframework.security.core.userdetails.User.withUsername(user.getUsername())
                .password(user.getPasswordHash())
                .authorities(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()))
                .disabled(!user.isEnabled())
                .build();
    }
}
